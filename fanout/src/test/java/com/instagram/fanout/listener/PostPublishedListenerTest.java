package com.instagram.fanout.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.instagram.fanout.dto.PostPublishedEvent;
import com.instagram.fanout.service.FanoutService;
import com.instagram.fanout.service.helpers.InvalidEventException;

class PostPublishedListenerTest {

    private static final UUID POST = UUID.randomUUID();
    private static final UUID AUTHOR = UUID.randomUUID();
    private static final String VALID = "{\"postId\": \"%s\", \"authorId\": \"%s\", \"createdAt\": \"2026-12-05T10:00:00Z\"}"
            .formatted(POST, AUTHOR);

    @Test
    void aValidPayloadIsParsed() {
        assertThat(PostPublishedListener.parse(VALID))
                .isEqualTo(new PostPublishedEvent(POST, AUTHOR, Instant.parse("2026-12-05T10:00:00Z")));
    }

    @Test
    void theListenerDelegatesTheParsedEventToTheFanout() {
        FanoutService fanout = mock(FanoutService.class);

        new PostPublishedListener(fanout).onMessage(VALID);

        verify(fanout).fanOut(new PostPublishedEvent(POST, AUTHOR, Instant.parse("2026-12-05T10:00:00Z")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "not json",
            "",
            "[]",
            "{\"authorId\": \"a\", \"createdAt\": \"2026-12-05T10:00:00Z\"}",
            "{\"postId\": null, \"authorId\": \"a\", \"createdAt\": \"2026-12-05T10:00:00Z\"}",
            "{\"postId\": \"not-a-uuid\", \"authorId\": \"a\", \"createdAt\": \"2026-12-05T10:00:00Z\"}"})
    void invalidPayloadsAreRejectedAsInvalidEvents(String payload) {
        assertThatThrownBy(() -> PostPublishedListener.parse(payload)).isInstanceOf(InvalidEventException.class);
    }

    @Test
    void eachMissingFieldIsRejected() {
        String noAuthor = "{\"postId\": \"%s\", \"createdAt\": \"2026-12-05T10:00:00Z\"}".formatted(POST);
        String noCreatedAt = "{\"postId\": \"%s\", \"authorId\": \"%s\"}".formatted(POST, AUTHOR);
        String badCreatedAt = "{\"postId\": \"%s\", \"authorId\": \"%s\", \"createdAt\": \"yesterday\"}"
                .formatted(POST, AUTHOR);

        assertThatThrownBy(() -> PostPublishedListener.parse(noAuthor)).isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> PostPublishedListener.parse(noCreatedAt)).isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> PostPublishedListener.parse(badCreatedAt)).isInstanceOf(InvalidEventException.class);
    }
}
