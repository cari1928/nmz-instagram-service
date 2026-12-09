package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

import com.instagram.it.SeedUsers.SeedUser;

/** {@code POST} and {@code DELETE /v1/posts/{postId}/like}. */
class PostLikeIT extends AbstractIT {

    private static final SeedUser ANN = SeedUsers.ANN;
    private static final SeedUser BOB = SeedUsers.BOB;
    private static final SeedUser CARA = SeedUsers.CARA;
    private static final SeedUser EVE = SeedUsers.EVE;

    private LikeHelper likes;
    private UUID postId;

    @BeforeEach
    void createPost() {
        likes = new LikeHelper(auth, jdbc);
        postId = new PostFlow(client, auth, ANN).newPost("hi");
    }

    /** Runs before {@code AbstractIT.resetData} (subclass {@code @AfterEach} methods run first). */
    @AfterEach
    void countersMatchTheLikeRows() {
        likes.assertCountersMatchLikes();
    }

    @Test
    void likeCreatesTheRowAndRaisesTheCounter() {
        likes.like(auth.login(BOB), postId.toString()).expectStatus().isOk()
                .expectBody().jsonPath("$.liked").isEqualTo(true);

        assertThat(likes.likeCount(postId)).isEqualTo(1);
        assertThat(likes.activeRows(postId, BOB)).isEqualTo(1);
    }

    @Test
    void likingTwiceChangesNothing() {
        String bob = auth.login(BOB);
        likes.like(bob, postId.toString()).expectStatus().isOk();

        likes.like(bob, postId.toString()).expectStatus().isOk().expectBody().jsonPath("$.liked").isEqualTo(true);

        assertThat(likes.likeCount(postId)).isEqualTo(1);
        assertThat(likes.totalRows(postId, BOB)).isEqualTo(1);
    }

    @Test
    void unlikeSoftDeletesAndLowersTheCounter() {
        String bob = auth.login(BOB);
        likes.like(bob, postId.toString()).expectStatus().isOk();

        likes.unlike(bob, postId.toString()).expectStatus().isOk()
                .expectBody().jsonPath("$.liked").isEqualTo(false);

        assertThat(likes.likeCount(postId)).isZero();
        assertThat(likes.totalRows(postId, BOB)).isEqualTo(1);
        assertThat(likes.activeRows(postId, BOB)).isZero();
    }

    @Test
    void unlikingWithoutALikeIsASuccessfulNoOp() {
        likes.unlike(auth.login(BOB), postId.toString()).expectStatus().isOk()
                .expectBody().jsonPath("$.liked").isEqualTo(false);

        assertThat(likes.likeCount(postId)).isZero();
        assertThat(likes.totalRows(postId, BOB)).isZero();
    }

    @Test
    void likeUnlikeLikeAgainRevivesTheSameRow() {
        String bob = auth.login(BOB);

        likes.like(bob, postId.toString()).expectStatus().isOk();
        likes.unlike(bob, postId.toString()).expectStatus().isOk();
        likes.like(bob, postId.toString()).expectStatus().isOk();

        assertThat(likes.likeCount(postId)).isEqualTo(1);
        assertThat(likes.totalRows(postId, BOB)).isEqualTo(1);
        assertThat(likes.activeRows(postId, BOB)).isEqualTo(1);
    }

    @Test
    void usersAreIndependent() {
        String bob = auth.login(BOB);
        String cara = auth.login(CARA);
        likes.like(bob, postId.toString()).expectStatus().isOk();
        likes.like(cara, postId.toString()).expectStatus().isOk();
        assertThat(likes.likeCount(postId)).isEqualTo(2);

        likes.unlike(cara, postId.toString()).expectStatus().isOk();
        likes.unlike(auth.login(EVE), postId.toString()).expectStatus().isOk(); // eve never liked

        assertThat(likes.likeCount(postId)).isEqualTo(1);
        assertThat(likes.activeRows(postId, BOB)).isEqualTo(1);
        assertThat(likes.activeRows(postId, CARA)).isZero();
    }

    @Test
    void authorMayLikeTheirOwnPost() {
        likes.like(auth.login(ANN), postId.toString()).expectStatus().isOk();

        assertThat(likes.likeCount(postId)).isEqualTo(1);
    }

    @Test
    void unknownPostIs404ForBothVerbs() {
        String bob = auth.login(BOB);
        String ghost = UUID.randomUUID().toString();

        likes.like(bob, ghost).expectStatus().isNotFound().expectHeader()
                .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        likes.unlike(bob, ghost).expectStatus().isNotFound().expectHeader()
                .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void nonPublishedPostIs404ForBothVerbsAndLeavesTheCounter() {
        String bob = auth.login(BOB);
        likes.like(bob, postId.toString()).expectStatus().isOk();

        for (String status : List.of("PROCESSING", "DELETED")) {
            jdbc.update("UPDATE posts SET status = ? WHERE id = ?", status, postId);

            likes.like(auth.login(CARA), postId.toString()).expectStatus().isNotFound();
            likes.unlike(bob, postId.toString()).expectStatus().isNotFound();

            assertThat(likes.likeCount(postId)).isEqualTo(1);
            assertThat(likes.activeRows(postId, BOB)).isEqualTo(1);
            assertThat(likes.totalRows(postId, CARA)).isZero();
        }
    }

    @Test
    void malformedPostIdIs400ForBothVerbs() {
        String bob = auth.login(BOB);

        likes.like(bob, "not-a-uuid").expectStatus().isBadRequest();
        likes.unlike(bob, "not-a-uuid").expectStatus().isBadRequest();
    }

    @Test
    void missingExpiredAndTamperedTokensAre401() {
        String valid = auth.login(BOB);
        List<String> tokens = new ArrayList<>();
        tokens.add(null);
        tokens.add(auth.expiredToken(BOB.id(), "bob"));
        tokens.add(auth.tamperedToken(valid));

        for (String token : tokens) {
            likes.like(token, postId.toString()).expectStatus().isUnauthorized();
            likes.unlike(token, postId.toString()).expectStatus().isUnauthorized();
        }
        assertThat(likes.likeCount(postId)).isZero();
    }

    @Test
    void concurrentLikesFromOneUserCountOnce() {
        String bob = auth.login(BOB);

        runTogether(8, () -> likes.like(bob, postId.toString()));

        assertThat(likes.likeCount(postId)).isEqualTo(1);
        assertThat(likes.totalRows(postId, BOB)).isEqualTo(1);
    }

    @Test
    void concurrentUnlikesFromOneUserCountOnce() {
        String bob = auth.login(BOB);
        likes.like(bob, postId.toString()).expectStatus().isOk();

        runTogether(8, () -> likes.unlike(bob, postId.toString()));

        assertThat(likes.likeCount(postId)).isZero();
        assertThat(likes.activeRows(postId, BOB)).isZero();
    }

    @Test
    void concurrentLikesFromDifferentUsersAllCount() {
        List<String> tokens = SeedUsers.ALL.stream().map(auth::login).toList();
        int[] next = {0};
        Object lock = new Object();

        runTogether(tokens.size(), () -> {
            String token;
            synchronized (lock) {
                token = tokens.get(next[0]++);
            }
            return likes.like(token, postId.toString());
        });

        assertThat(likes.likeCount(postId)).isEqualTo(SeedUsers.ALL.size());
    }

    @Test
    void concurrentLikeAndUnlikeMixKeepsTheCounterConsistent() {
        String bob = auth.login(BOB);
        int[] next = {0};
        Object lock = new Object();

        runTogether(20, () -> {
            boolean like;
            synchronized (lock) {
                like = next[0]++ % 2 == 0;
            }
            return like ? likes.like(bob, postId.toString()) : likes.unlike(bob, postId.toString());
        });

        assertThat(likes.likeCount(postId)).isEqualTo(likes.activeRows(postId, BOB));
        assertThat(likes.totalRows(postId, BOB)).isLessThanOrEqualTo(1);
    }

    /** Runs {@code threads} calls released at the same moment and expects every one to answer 200. */
    private static void runTogether(int threads, Supplier<ResponseSpec> call) {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    call.get().expectStatus().isOk();
                    return null;
                }));
            }
            ready.await(10, TimeUnit.SECONDS);
            start.countDown();
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        } catch (Exception e) {
            throw new AssertionError("concurrent calls failed", e);
        } finally {
            pool.shutdownNow();
        }
    }
}
