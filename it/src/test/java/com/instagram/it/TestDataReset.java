package com.instagram.it;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.instagram.it.SeedUsers.SeedFollow;
import com.instagram.it.SeedUsers.SeedUser;

/**
 * Restores Postgres and Redis to the seed state. Feature ITs call {@link #reset()} in
 * {@code @BeforeEach} or {@code @AfterEach}.
 */
@Component
public class TestDataReset {

    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;

    public TestDataReset(JdbcTemplate jdbc, StringRedisTemplate redis) {
        this.jdbc = jdbc;
        this.redis = redis;
    }

    /** Deletes everything that is not seed data, restores the seed users' fields and flushes Redis. */
    @Transactional
    public void reset() {
        jdbc.update("DELETE FROM outbox_events");
        jdbc.update("DELETE FROM posts");
        jdbc.update("UPDATE users SET avatar_media_id = NULL");
        jdbc.update("DELETE FROM media");
        restoreSeedFollows();
        jdbc.update("DELETE FROM users WHERE id NOT IN (%s)".formatted(placeholders(SeedUsers.ALL.size())),
                seedUserIds().toArray());
        SeedUsers.ALL.forEach(this::restoreUser);
        redis.execute((RedisCallback<Void>) connection -> {
            connection.serverCommands().flushAll();
            return null;
        });
    }

    private void restoreSeedFollows() {
        jdbc.update("DELETE FROM follows");
        for (SeedFollow f : SeedUsers.FOLLOWS) {
            jdbc.update("INSERT INTO follows (follower_id, followee_id) VALUES (?, ?)",
                    f.follower().id(), f.followee().id());
        }
    }

    private void restoreUser(SeedUser u) {
        jdbc.update("""
                UPDATE users SET full_name = ?, bio = NULL, is_celebrity = false,
                                 follower_count = ?, following_count = ?
                WHERE id = ?""", u.fullName(), u.followerCount(), u.followingCount(), u.id());
    }

    private List<UUID> seedUserIds() {
        return SeedUsers.ALL.stream().map(SeedUser::id).toList();
    }

    private static String placeholders(int n) {
        return String.join(", ", Collections.nCopies(n, "?"));
    }
}
