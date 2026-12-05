package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/** What the feed hides: unfollowed authors, unpublished or missing posts, authors the caller never followed. */
class FeedFilterIT extends AbstractFeedIT {

    @Test
    void unfollowingHidesThePostsButKeepsTheirEntriesAndFollowingBringsThemBack() {
        List<UUID> posts = seedPosts(SeedUsers.BOB, SeedUsers.ANN, BASE, 3);
        String bob = token(SeedUsers.BOB);
        FollowHelper follows = new FollowHelper(auth, jdbc);
        assertThat(feed.feed(bob, null, null).postIds()).containsExactlyElementsOf(newestFirst(posts));

        follows.unfollow(bob, SeedUsers.ANN.id()).expectStatus().is2xxSuccessful();
        assertThat(feed.feed(bob, null, null).postIds()).isEmpty();
        assertThat(redisFeed.postIds(SeedUsers.BOB.id())).hasSize(3);

        follows.follow(bob, SeedUsers.ANN.id()).expectStatus().isOk();
        assertThat(feed.feed(bob, null, null).postIds()).containsExactlyElementsOf(newestFirst(posts));
    }

    @Test
    void aUserSeesTheirOwnPosts() {
        List<UUID> posts = seedPosts(SeedUsers.ANN, SeedUsers.ANN, BASE, 2);

        assertThat(feed.feed(token(SeedUsers.ANN), null, null).postIds()).containsExactlyElementsOf(newestFirst(posts));
    }

    @Test
    void deletedProcessingAndMissingPostsAreHiddenAndStaleEntriesRemoved() {
        UUID valid = seedPost(SeedUsers.BOB, SeedUsers.ANN, BASE);
        UUID deleted = seedPost(SeedUsers.BOB, SeedUsers.ANN, BASE.plusMillis(1), "DELETED");
        UUID processing = seedPost(SeedUsers.BOB, SeedUsers.ANN, BASE.plusMillis(2), "PROCESSING");
        UUID missing = UUID.randomUUID();
        seeder.put(SeedUsers.BOB.id(), missing, BASE.plusMillis(3).toEpochMilli());

        FeedClient.Page page = feed.feed(token(SeedUsers.BOB), null, null);

        assertThat(page.postIds()).containsExactly(valid.toString());
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(redisFeed.postIds(SeedUsers.BOB.id()))
                .containsExactlyInAnyOrder(valid.toString(), processing.toString())
                .doesNotContain(deleted.toString(), missing.toString()));
    }

    @Test
    void validAndInvalidEntriesInterleavedStillFillPagesAndTheWalkReturnsEachValidPostOnce() {
        List<UUID> valid = new java.util.ArrayList<>();
        for (int i = 0; i < 7; i++) {
            valid.add(seedPost(SeedUsers.BOB, SeedUsers.ANN, BASE.plusMillis(i * 10L)));
            seedPost(SeedUsers.BOB, SeedUsers.ANN, BASE.plusMillis(i * 10L + 3), i % 2 == 0 ? "DELETED" : "PROCESSING");
            seedPost(SeedUsers.BOB, SeedUsers.DAN, BASE.plusMillis(i * 10L + 6));
        }
        String bob = token(SeedUsers.BOB);

        assertThat(feed.feed(bob, 3, null).postIds()).hasSize(3)
                .containsExactlyElementsOf(newestFirst(valid).subList(0, 3));
        assertThat(feed.walk(bob, 3).postIds()).containsExactlyElementsOf(newestFirst(valid));
    }

    @Test
    void postsOfAuthorsTheCallerDoesNotFollowNeverAppear() {
        seedPost(SeedUsers.BOB, SeedUsers.DAN, BASE);
        UUID annsPost = seedPost(SeedUsers.BOB, SeedUsers.ANN, BASE.plusMillis(1));

        assertThat(feed.walk(token(SeedUsers.BOB), null).postIds()).containsExactly(annsPost.toString());
    }
}
