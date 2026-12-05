package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

import com.instagram.it.SeedUsers.SeedUser;
import com.jayway.jsonpath.JsonPath;

class FollowIT extends AbstractIT {

    private static final SeedUser ANN = SeedUsers.ANN;
    private static final SeedUser BOB = SeedUsers.BOB;
    private static final SeedUser CARA = SeedUsers.CARA;
    private static final SeedUser EVE = SeedUsers.EVE;
    private static final SeedUser FINN = SeedUsers.FINN;

    /** Runs before {@code AbstractIT.resetData} (subclass {@code @AfterEach} methods run first). */
    @AfterEach
    void countersMatchTheFollowRows() {
        follows.assertCountersMatchFollows();
    }

    @Test
    void followCreatesTheRowAndRaisesBothCounters() {
        String token = auth.login(EVE);

        follows.follow(token, ANN.id()).expectStatus().isOk().expectBody().jsonPath("$.following").isEqualTo(true);

        assertThat(rowExists(EVE, ANN)).isTrue();
        assertThat(followerCount(ANN)).isEqualTo(5);
        assertThat(followingCount(EVE)).isEqualTo(1);
        auth.get("/v1/users/" + ANN.id(), token).expectStatus().isOk()
                .expectBody().jsonPath("$.isFollowedByMe").isEqualTo(true);
    }

    @Test
    void followIsIdempotent() {
        String eve = auth.login(EVE);
        follows.follow(eve, ANN.id()).expectStatus().isOk();

        follows.follow(eve, ANN.id()).expectStatus().isOk();
        follows.follow(auth.login(BOB), ANN.id()).expectStatus().isOk(); // already followed in the seed

        assertThat(followerCount(ANN)).isEqualTo(5);
        assertThat(followingCount(EVE)).isEqualTo(1);
        assertThat(followingCount(BOB)).isEqualTo(2);
    }

    @Test
    void unfollowRemovesTheRowAndLowersBothCounters() {
        follows.unfollow(auth.login(BOB), CARA.id()).expectStatus().isOk()
                .expectBody().jsonPath("$.following").isEqualTo(false);

        assertThat(rowExists(BOB, CARA)).isFalse();
        assertThat(followerCount(CARA)).isZero();
        assertThat(followingCount(BOB)).isEqualTo(1);
    }

    @Test
    void unfollowIsIdempotent() {
        String bob = auth.login(BOB);
        follows.unfollow(bob, CARA.id()).expectStatus().isOk();

        follows.unfollow(bob, CARA.id()).expectStatus().isOk();
        follows.unfollow(auth.login(EVE), ANN.id()).expectStatus().isOk(); // eve never followed ann

        assertThat(followerCount(CARA)).isZero();
        assertThat(followingCount(BOB)).isEqualTo(1);
        assertThat(followerCount(ANN)).isEqualTo(4);
        assertThat(followingCount(EVE)).isZero();
    }

    @Test
    void followThenUnfollowRestoresTheCounters() {
        String eve = auth.login(EVE);

        follows.follow(eve, ANN.id()).expectStatus().isOk();
        follows.unfollow(eve, ANN.id()).expectStatus().isOk();

        assertThat(followerCount(ANN)).isEqualTo(4);
        assertThat(followingCount(EVE)).isZero();
        assertThat(rowExists(EVE, ANN)).isFalse();
    }

    @Test
    void unfollowingOneDirectionLeavesTheOtherInPlace() {
        assertThat(rowExists(ANN, BOB)).isTrue();
        assertThat(rowExists(BOB, ANN)).isTrue();

        follows.unfollow(auth.login(BOB), ANN.id()).expectStatus().isOk();

        assertThat(rowExists(BOB, ANN)).isFalse();
        assertThat(rowExists(ANN, BOB)).isTrue();
    }

    @Test
    void errorsAreProblemJson() {
        String eve = auth.login(EVE);
        UUID ghost = UUID.fromString("00000000-0000-4000-8000-0000000000ff");

        for (var call : List.<Function<UUID, ResponseSpec>>of(
                id -> follows.follow(eve, id), id -> follows.unfollow(eve, id))) {
            call.apply(EVE.id()).expectStatus().isBadRequest().expectHeader()
                    .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
            call.apply(ghost).expectStatus().isNotFound().expectHeader()
                    .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        }
        auth.post("/v1/users/not-a-uuid/follow", "{}", eve).expectStatus().isBadRequest();
        auth.delete("/v1/users/not-a-uuid/follow", eve).expectStatus().isBadRequest();
        auth.post("/v1/users/" + ANN.id() + "/follow", "{}", null).expectStatus().isUnauthorized()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        auth.delete("/v1/users/" + ANN.id() + "/follow", null).expectStatus().isUnauthorized();
    }

    @Test
    void followEvictsBothProfilesAndTheNextReadShowsTheNewCount() {
        String eve = auth.login(EVE);
        cacheProfiles(eve, ANN, EVE);

        follows.follow(eve, ANN.id()).expectStatus().isOk();

        assertThat(redis.hasKey(key(ANN))).isFalse();
        assertThat(redis.hasKey(key(EVE))).isFalse();
        assertThat(followerCountSeenBy(eve, ANN)).isEqualTo(5);
    }

    @Test
    void unfollowEvictsBothProfilesAndTheNextReadShowsTheNewCount() {
        String bob = auth.login(BOB);
        cacheProfiles(bob, CARA, BOB);

        follows.unfollow(bob, CARA.id()).expectStatus().isOk();

        assertThat(redis.hasKey(key(CARA))).isFalse();
        assertThat(redis.hasKey(key(BOB))).isFalse();
        assertThat(followerCountSeenBy(bob, CARA)).isZero();
    }

    @Test
    void aNoOpFollowLeavesTheCachedProfileInPlace() {
        String eve = auth.login(EVE);
        follows.follow(eve, ANN.id()).expectStatus().isOk();
        cacheProfiles(eve, ANN);

        follows.follow(eve, ANN.id()).expectStatus().isOk();

        assertThat(redis.hasKey(key(ANN))).isTrue();
    }

    @Test
    void theDatabaseRejectsSelfFollowsAndDuplicates() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO follows (follower_id, followee_id) VALUES (?, ?)",
                EVE.id(), EVE.id())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO follows (follower_id, followee_id) VALUES (?, ?)",
                BOB.id(), ANN.id())).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void tenIdenticalFollowsLeaveOneRowAndRaiseTheCountersByOne() throws Exception {
        String finn = auth.login(FINN);

        runConcurrently(10, i -> follows.follow(finn, CARA.id()).expectStatus().isOk());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM follows WHERE follower_id = ? AND followee_id = ?",
                Integer.class, FINN.id(), CARA.id())).isEqualTo(1);
        assertThat(followerCount(CARA)).isEqualTo(2);
        assertThat(followingCount(FINN)).isEqualTo(2);
    }

    @Test
    void tenIdenticalUnfollowsLowerTheCountersByOne() throws Exception {
        String bob = auth.login(BOB);

        runConcurrently(10, i -> follows.unfollow(bob, CARA.id()).expectStatus().isOk());

        assertThat(rowExists(BOB, CARA)).isFalse();
        assertThat(followerCount(CARA)).isZero();
        assertThat(followingCount(BOB)).isEqualTo(1);
    }

    @Test
    void followsInBothDirectionsAtOnceCreateBothRowsWithoutDeadlock() throws Exception {
        String finn = auth.login(FINN);
        String cara = auth.login(SeedUsers.CARA);

        runConcurrently(10, i -> {
            if (i % 2 == 0) {
                follows.follow(finn, CARA.id()).expectStatus().isOk();
            } else {
                follows.follow(cara, FINN.id()).expectStatus().isOk();
            }
        });

        assertThat(rowExists(FINN, CARA)).isTrue();
        assertThat(rowExists(CARA, FINN)).isTrue();
        assertThat(followerCount(CARA)).isEqualTo(2);
        assertThat(followerCount(FINN)).isEqualTo(1);
    }

    private void cacheProfiles(String token, SeedUser... users) {
        for (SeedUser user : users) {
            auth.get("/v1/users/" + user.id(), token).expectStatus().isOk();
            assertThat(redis.hasKey(key(user))).isTrue();
        }
    }

    private int followerCountSeenBy(String token, SeedUser user) {
        String body = auth.get("/v1/users/" + user.id(), token).expectStatus().isOk()
                .returnResult(String.class).getResponseBody();
        return JsonPath.read(body, "$.followerCount");
    }

    private boolean rowExists(SeedUser follower, SeedUser followee) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM follows WHERE follower_id = ? AND followee_id = ?)", Boolean.class,
                follower.id(), followee.id()));
    }

    private int followerCount(SeedUser user) {
        return jdbc.queryForObject("SELECT follower_count FROM users WHERE id = ?", Integer.class, user.id());
    }

    private int followingCount(SeedUser user) {
        return jdbc.queryForObject("SELECT following_count FROM users WHERE id = ?", Integer.class, user.id());
    }

    private static String key(SeedUser user) {
        return "user:" + user.id();
    }

    /** Runs {@code task} on {@code threads} threads released together by a latch; rethrows the first failure. */
    private static void runConcurrently(int threads, Consumer<Integer> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    task.accept(index);
                    return null;
                }));
            }
            ready.await();
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
