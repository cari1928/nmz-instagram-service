package com.instagram.posts.service.helpers;

import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.instagram.posts.dao.entity.OutboxEvent;
import com.instagram.posts.dao.entity.Post;

/** Builds outbox rows. */
@Component
public class OutboxEventFactory {

    public static final String POST_PUBLISHED = "PostPublished";

    /**
     * Builds the unpublished {@code PostPublished} event for a post.
     *
     * @param post the post that was just created
     * @return an outbox row with payload {@code postId}, {@code authorId}, {@code createdAt}
     */
    public OutboxEvent postPublished(Post post) {
        Map<String, Object> payload = Map.of(
                "postId", post.getId().toString(),
                "authorId", post.getAuthorId().toString(),
                "createdAt", post.getCreatedAt().toString());
        return new OutboxEvent(UUID.randomUUID(), post.getId(), POST_PUBLISHED, payload);
    }
}
