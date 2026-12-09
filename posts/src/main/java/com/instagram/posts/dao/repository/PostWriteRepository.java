package com.instagram.posts.dao.repository;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Targeted writes on posts, as single atomic statements. */
@Repository
public class PostWriteRepository {

    private final JdbcClient jdbc;

    public PostWriteRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Sets a post's caption in one statement, so concurrent edits run one after the other and the last wins. Only the
     * author's non-{@code DELETED} post matches.
     *
     * @param postId the post
     * @param authorId the caller, who must be the author
     * @param caption the new caption
     * @return the number of rows updated: 1, or 0 if the post is gone, deleted or not the caller's
     */
    public int updateCaption(UUID postId, UUID authorId, String caption) {
        return jdbc.sql("""
                UPDATE posts SET caption = :caption
                WHERE id = :id AND author_id = :authorId AND status <> 'DELETED'""")
                .param("caption", caption).param("id", postId).param("authorId", authorId).update();
    }
}
