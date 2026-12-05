package com.instagram.posts.service.helpers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.instagram.posts.dao.entity.PostStatus;
import com.instagram.posts.dto.CachedPost;

class PostCacheTest {

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final PostCache cache = new PostCache(redis);
    private final CachedPost post = new CachedPost(UUID.randomUUID(), "hi", PostStatus.PUBLISHED,
            Instant.parse("2026-12-05T10:00:00Z"), Map.of("1080", "renditions/x_1080.jpg"));

    @Test
    void redisFailuresLookLikeAMissAndNeverThrow() {
        when(redis.opsForHash()).thenThrow(new IllegalStateException("redis down"));
        when(redis.delete(org.mockito.ArgumentMatchers.anyString())).thenThrow(new IllegalStateException("redis down"));
        UUID id = UUID.randomUUID();

        Optional<CachedPost> result = cache.get(id);
        cache.put(id, post);
        cache.evict(id);

        assertThat(result).isEmpty();
    }
}
