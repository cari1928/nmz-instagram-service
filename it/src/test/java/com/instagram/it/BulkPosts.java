package com.instagram.it;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Inserts posts straight into Postgres for the paging and cap tests. A post needs its own media row (unique
 * {@code media_id}), so each insert creates both. Must follow the columns of {@code posts} and {@code media}.
 */
public final class BulkPosts {

    private BulkPosts() {
    }

    /**
     * Inserts {@code count} published posts with one second between them, ending an hour ago (older than any post
     * the test creates through the API).
     *
     * @param jdbc the template
     * @param authorId the author
     * @param count how many posts
     */
    public static void insert(JdbcTemplate jdbc, UUID authorId, int count) {
        jdbc.update("""
                WITH m AS (
                    INSERT INTO media (id, owner_id, s3_key, content_type, size_bytes, status, renditions)
                    SELECT gen_random_uuid(), ?, 'originals/bulk.jpg', 'image/jpeg', 1, 'READY',
                           '{"1080": "renditions/bulk_1080.jpg"}'::jsonb
                    FROM generate_series(1, ?)
                    RETURNING id),
                numbered AS (SELECT id, row_number() OVER () AS rn FROM m)
                INSERT INTO posts (id, author_id, media_id, caption, status, idempotency_key, created_at)
                SELECT gen_random_uuid(), ?, id, 'bulk ' || rn, 'PUBLISHED', gen_random_uuid(),
                       now() - interval '1 hour' - (rn * interval '1 second')
                FROM numbered""", authorId, count, authorId);
    }

    /**
     * Inserts one post with an exact timestamp and status.
     *
     * @param jdbc the template
     * @param authorId the author
     * @param createdAt a timestamptz literal, e.g. {@code 2026-12-05T10:00:02.000100Z}
     * @param status {@code PUBLISHED}, {@code PROCESSING} or {@code DELETED}
     * @return the new post id
     */
    public static UUID insertAt(JdbcTemplate jdbc, UUID authorId, String createdAt, String status) {
        UUID mediaId = UUID.randomUUID();
        UUID postId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO media (id, owner_id, s3_key, content_type, size_bytes, status, renditions)
                VALUES (?, ?, 'originals/at.jpg', 'image/jpeg', 1, 'READY', '{"1080": "renditions/at_1080.jpg"}'::jsonb)""",
                mediaId, authorId);
        jdbc.update("""
                INSERT INTO posts (id, author_id, media_id, caption, status, idempotency_key, created_at)
                VALUES (?, ?, ?, 'at', ?, ?, ?::timestamptz)""", postId, authorId, mediaId, status, UUID.randomUUID(),
                createdAt);
        return postId;
    }

    /**
     * Inserts one post (and its media row) with a chosen author, caption, creation time and status.
     *
     * @param jdbc the template
     * @param authorId the author
     * @param caption the caption
     * @param createdAt the creation time, which a test also uses as the feed score (epoch milliseconds)
     * @param status {@code PUBLISHED}, {@code PROCESSING} or {@code DELETED}
     * @return the new post id
     */
    public static UUID insert(JdbcTemplate jdbc, UUID authorId, String caption, java.time.Instant createdAt,
            String status) {
        UUID mediaId = UUID.randomUUID();
        UUID postId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO media (id, owner_id, s3_key, content_type, size_bytes, status, renditions)
                VALUES (?, ?, 'originals/seed.jpg', 'image/jpeg', 1, 'READY',
                        '{"1080": "renditions/seed_1080.jpg"}'::jsonb)""", mediaId, authorId);
        jdbc.update("""
                INSERT INTO posts (id, author_id, media_id, caption, status, idempotency_key, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)""", postId, authorId, mediaId, caption, status, UUID.randomUUID(),
                java.sql.Timestamp.from(createdAt));
        return postId;
    }
}
