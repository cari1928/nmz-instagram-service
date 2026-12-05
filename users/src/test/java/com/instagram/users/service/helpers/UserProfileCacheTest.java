package com.instagram.users.service.helpers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.instagram.users.dto.PublicProfile;

class UserProfileCacheTest {

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final HashOperations<String, Object, Object> hash = mock(HashOperations.class);
    private final UserProfileCache cache = new UserProfileCache(redis);
    private final UUID id = UUID.randomUUID();

    UserProfileCacheTest() {
        when(redis.opsForHash()).thenReturn(hash);
    }

    @Test
    @SuppressWarnings("unchecked")
    void putStoresTheHashWithATenMinuteTtlAndSkipsNullFields() {
        cache.put(new PublicProfile(id, "bob", null, "hi", null, 3, 4));

        ArgumentCaptor<Map<String, String>> fields = ArgumentCaptor.forClass(Map.class);
        verify(hash).putAll(eq("user:" + id), fields.capture());
        assertThat(fields.getValue()).containsOnlyKeys("username", "bio", "followerCount", "followingCount");
        verify(redis).expire("user:" + id, Duration.ofMinutes(10));
    }

    @Test
    void getRebuildsTheProfileFromTheHash() {
        when(hash.entries("user:" + id)).thenReturn(Map.of("username", "bob", "bio", "hi",
                "followerCount", "3", "followingCount", "4"));

        assertThat(cache.get(id)).contains(new PublicProfile(id, "bob", null, "hi", null, 3, 4));
    }

    @Test
    void getOnAMissIsEmpty() {
        when(hash.entries("user:" + id)).thenReturn(Map.of());

        assertThat(cache.get(id)).isEmpty();
    }

    @Test
    void redisFailuresAreSwallowed() {
        when(hash.entries("user:" + id)).thenThrow(new RedisConnectionFailureException("down"));
        doThrow(new RedisConnectionFailureException("down")).when(hash).putAll(eq("user:" + id), anyMap());
        when(redis.delete("user:" + id)).thenThrow(new RedisConnectionFailureException("down"));

        assertThat(cache.get(id)).isEmpty();
        assertThatCode(() -> cache.put(new PublicProfile(id, "bob", null, null, null, 0, 0))).doesNotThrowAnyException();
        assertThatCode(() -> cache.evict(id)).doesNotThrowAnyException();
    }

    @Test
    void evictDeletesTheKey() {
        cache.evict(id);

        verify(redis).delete("user:" + id);
    }
}
