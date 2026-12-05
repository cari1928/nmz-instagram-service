package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

/** Paging over feeds written directly into Redis (the read side only). */
class FeedPagingIT extends AbstractFeedIT {

    @Test
    void defaultLimitIs20() {
        List<UUID> posts = seedPosts(SeedUsers.BOB, SeedUsers.ANN, BASE, 25);
        String bob = token(SeedUsers.BOB);

        FeedClient.Page first = feed.feed(bob, null, null);
        assertThat(first.postIds()).hasSize(20).containsExactlyElementsOf(newestFirst(posts).subList(0, 20));
        assertThat(first.nextCursor()).isNotNull();

        FeedClient.Page second = feed.feed(bob, null, first.nextCursor());
        assertThat(second.postIds()).containsExactlyElementsOf(newestFirst(posts).subList(20, 25));
        assertThat(second.nextCursor()).isNull();
    }

    @Test
    void limitIsCappedAt50() {
        seedPosts(SeedUsers.BOB, SeedUsers.ANN, BASE, 60);

        assertThat(feed.feed(token(SeedUsers.BOB), 500, null).postIds()).hasSize(50);
    }

    @Test
    void walkingInPagesOf20ReturnsEverythingOnceNewestFirst() {
        List<UUID> posts = seedPosts(SeedUsers.BOB, SeedUsers.ANN, BASE, 45);

        FeedClient.Walk walk = feed.walk(token(SeedUsers.BOB), 20);

        assertThat(walk.postIds()).containsExactlyElementsOf(newestFirst(posts));
        assertThat(walk.pages()).isEqualTo(3);
    }

    @Test
    void limitOneOverThreeEntriesReturnsEachOnce() {
        List<UUID> posts = seedPosts(SeedUsers.BOB, SeedUsers.ANN, BASE, 3);

        FeedClient.Walk walk = feed.walk(token(SeedUsers.BOB), 1);

        assertThat(walk.postIds()).containsExactlyElementsOf(newestFirst(posts));
    }

    @Test
    void entriesWithTheSameScoreAreWalkedOnceInDescendingIdOrder() {
        Instant sameInstant = BASE;
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ids.add(seedPost(SeedUsers.BOB, SeedUsers.ANN, sameInstant).toString());
        }

        FeedClient.Walk walk = feed.walk(token(SeedUsers.BOB), 2);

        // Redis orders equal scores by member; the feed reads them in descending string order
        List<String> expected = ids.stream().sorted(Comparator.reverseOrder()).collect(Collectors.toList());
        assertThat(walk.postIds()).containsExactlyElementsOf(expected);
        assertThat(walk.pages()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void aNewPostBetweenPagesDoesNotDuplicateOrDropAnythingOfTheOriginalSet() {
        List<UUID> original = seedPosts(SeedUsers.BOB, SeedUsers.ANN, BASE, 5);
        String bob = token(SeedUsers.BOB);
        FeedClient.Page first = feed.feed(bob, 2, null);

        UUID fresh = new PostFlow(client, auth, SeedUsers.ANN).newPost("fresh");
        barrier.awaitIdle();
        List<String> seen = new ArrayList<>(first.postIds());
        String cursor = first.nextCursor();
        while (cursor != null) {
            FeedClient.Page page = feed.feed(bob, 2, cursor);
            seen.addAll(page.postIds());
            cursor = page.nextCursor();
        }

        assertThat(seen).containsExactlyElementsOf(newestFirst(original)).doesNotContain(fresh.toString());
    }

    @Test
    void theScanLimitGivesShortPagesButTheWalkStillFindsEverything() {
        // bob does not follow dan; 250 of dan's entries are newer than annss three
        List<UUID> anns = seedPosts(SeedUsers.BOB, SeedUsers.ANN, BASE, 3);
        seedPosts(SeedUsers.BOB, SeedUsers.DAN, BASE.plusSeconds(60), 250);
        String bob = token(SeedUsers.BOB);

        FeedClient.Page first = feed.feed(bob, null, null);
        assertThat(first.postIds()).isEmpty();
        assertThat(first.nextCursor()).isNotNull();

        FeedClient.Walk walk = feed.walk(bob, null);
        assertThat(walk.postIds()).containsExactlyElementsOf(newestFirst(anns));
        assertThat(walk.pages()).isGreaterThanOrEqualTo(2);
    }
}
