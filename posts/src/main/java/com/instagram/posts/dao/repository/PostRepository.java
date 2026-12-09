package com.instagram.posts.dao.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.instagram.posts.dao.entity.Post;
import com.instagram.posts.dao.entity.PostStatus;

public interface PostRepository extends JpaRepository<Post, UUID> {

    /**
     * Finds the post an author created with the given idempotency key.
     *
     * @param authorId the author
     * @param idempotencyKey the client's key
     * @return the post, or empty if the key was never used by this author
     */
    Optional<Post> findByAuthorIdAndIdempotencyKey(UUID authorId, UUID idempotencyKey);

    /**
     * Tells whether a media item is already attached to a post.
     *
     * @param mediaId the media id
     * @return true if a post uses it
     */
    boolean existsByMediaId(UUID mediaId);

    /**
     * Tells whether a post exists with the given status.
     *
     * @param id the post id
     * @param status the status to match
     * @return true if such a post exists
     */
    boolean existsByIdAndStatus(UUID id, PostStatus status);
}
