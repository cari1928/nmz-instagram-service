package com.instagram.posts.service.helpers;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.instagram.posts.dao.entity.OutboxEvent;
import com.instagram.posts.dao.entity.Post;
import com.instagram.posts.dao.entity.PostStatus;

class OutboxEventFactoryTest {

    @Test
    void buildsAnUnpublishedPostPublishedEvent() {
        Post post = new Post(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "hi", PostStatus.PUBLISHED,
                UUID.randomUUID(), Instant.parse("2026-12-05T10:00:00Z"));

        OutboxEvent event = new OutboxEventFactory().postPublished(post);

        assertThat(event.getType()).isEqualTo("PostPublished");
        assertThat(event.getAggregateId()).isEqualTo(post.getId());
        assertThat(event.isPublished()).isFalse();
        assertThat(event.getPayload()).containsOnly(
                java.util.Map.entry("postId", post.getId().toString()),
                java.util.Map.entry("authorId", post.getAuthorId().toString()),
                java.util.Map.entry("createdAt", "2026-12-05T10:00:00Z"));
    }
}
