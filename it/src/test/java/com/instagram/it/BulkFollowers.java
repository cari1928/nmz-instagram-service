package com.instagram.it;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Creates many extra followers of one user with a single SQL statement, for the paging and cap tests. Counters are
 * kept consistent; {@link TestDataReset} removes the extra users and follows.
 */
public class BulkFollowers {

    private final JdbcTemplate jdbc;

    public BulkFollowers(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Adds {@code count} users who each follow {@code target}.
     *
     * @param target the user who gains the followers
     * @param count how many extra users to create (named {@code bulk1}, {@code bulk2}, ...)
     */
    public void addFollowers(UUID target, int count) {
        jdbc.update("""
                WITH created AS (
                    INSERT INTO users (id, username, email, password_hash, following_count)
                    SELECT gen_random_uuid(), 'bulk' || g, 'bulk' || g || '@example.com', 'x', 1
                    FROM generate_series(1, ?::int) g
                    RETURNING id
                ), edges AS (
                    INSERT INTO follows (follower_id, followee_id) SELECT id, ? FROM created RETURNING 1
                )
                UPDATE users SET follower_count = follower_count + ? WHERE id = ?""",
                count, target, count, target);
    }
}
