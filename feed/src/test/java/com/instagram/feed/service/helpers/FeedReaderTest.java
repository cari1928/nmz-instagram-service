package com.instagram.feed.service.helpers;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.instagram.common.exception.ServiceUnavailableException;

class FeedReaderTest {

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final FeedReader reader = new FeedReader(redis);

    @Test
    void aRedisFailureWhileReadingIsServiceUnavailable() {
        when(redis.opsForZSet()).thenThrow(new IllegalStateException("redis down"));

        assertThatThrownBy(() -> reader.read(UUID.randomUUID(), null, 0, 21))
                .isInstanceOf(ServiceUnavailableException.class);
    }

    @Test
    void aFailureWhileRemovingStaleEntriesIsSwallowed() {
        when(redis.opsForZSet()).thenThrow(new IllegalStateException("redis down"));

        assertThatCode(() -> reader.remove(UUID.randomUUID(), List.of("a", "b"))).doesNotThrowAnyException();
    }
}
