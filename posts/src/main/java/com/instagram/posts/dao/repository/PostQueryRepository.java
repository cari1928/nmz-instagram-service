package com.instagram.posts.dao.repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.instagram.common.utilities.PageCursor;
import com.instagram.posts.dto.PostRow;

/** Keyset-paginated reads of posts. */
@Repository
public class PostQueryRepository {

    private final JdbcClient jdbc;

    public PostQueryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Reads an author's {@code PUBLISHED} posts, newest first. Ordering and the cursor compare at millisecond
     * precision, ties broken by post id.
     *
     * @param authorId the author
     * @param after the last row of the previous page, or null for the first page
     * @param limit maximum number of rows
     * @return the rows after the cursor
     */
    public List<PostRow> findPublishedByAuthor(UUID authorId, PageCursor after, int limit) {
        String keyset = after == null ? ""
                : " AND (date_trunc('milliseconds', created_at), id) < (:afterTs, :afterId)";
        var query = jdbc.sql("""
                SELECT id, media_id, caption, created_at FROM posts
                WHERE author_id = :authorId AND status = 'PUBLISHED'""" + keyset + """

                ORDER BY date_trunc('milliseconds', created_at) DESC, id DESC LIMIT :limit""")
                .param("authorId", authorId)
                .param("limit", limit);
        if (after != null) {
            query = query.param("afterTs", OffsetDateTime.ofInstant(Instant.ofEpochMilli(after.epochMs()), ZoneOffset.UTC))
                    .param("afterId", after.id());
        }
        return query.query((rs, n) -> new PostRow(rs.getObject("id", UUID.class),
                rs.getObject("media_id", UUID.class), rs.getString("caption"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant())).list();
    }
}
