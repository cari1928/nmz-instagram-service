package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.jayway.jsonpath.JsonPath;

/** Hydration caches: {@code post:{id}} and {@code user:{id}}. */
class FeedCacheIT extends AbstractFeedIT {

    @Test
    void afterTheFirstReadPostsAndAuthorsAreCachedWithATtl() {
        List<UUID> posts = seedPosts(SeedUsers.BOB, SeedUsers.ANN, BASE, 3);
        assertThat(redis.hasKey("post:" + posts.get(0))).isFalse();

        feed.feed(token(SeedUsers.BOB), null, null);

        for (UUID id : posts) {
            assertThat(redis.getExpire("post:" + id)).as("post:" + id).isBetween(1L, 600L);
        }
        assertThat(redis.hasKey("user:" + SeedUsers.ANN.id())).isTrue();
    }

    @Test
    void aChangedCaptionIsServedFromTheCacheUntilItsKeyIsDeleted() {
        UUID post = seedPost(SeedUsers.BOB, SeedUsers.ANN, BASE);
        String bob = token(SeedUsers.BOB);
        feed.feed(bob, null, null);

        jdbc.update("UPDATE posts SET caption = 'changed' WHERE id = ?", post);
        assertThat(captionOf(bob)).isEqualTo("c-" + BASE.toEpochMilli());
        redis.delete("post:" + post);
        assertThat(captionOf(bob)).isEqualTo("changed");
    }

    @Test
    void aPostWithoutARenditionIsReturnedWithAnEmptyMediaMap() {
        UUID post = seedPost(SeedUsers.BOB, SeedUsers.ANN, BASE);
        jdbc.update("UPDATE media SET renditions = NULL WHERE id = (SELECT media_id FROM posts WHERE id = ?)", post);

        FeedClient.Page page = feed.feed(token(SeedUsers.BOB), null, null);

        assertThat(page.postIds()).containsExactly(post.toString());
        assertThat(JsonPath.<java.util.Map<String, String>>read(page.body(), "$.items[0].media")).isEmpty();
    }

    private String captionOf(String token) {
        return JsonPath.read(feed.feed(token, null, null).body(), "$.items[0].caption");
    }
}
