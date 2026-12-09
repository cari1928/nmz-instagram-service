package com.instagram.it;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.instagram.it.SeedUsers.SeedFollow;
import com.instagram.it.SeedUsers.SeedUser;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;

/**
 * Restores Postgres and Redis to the seed state. Feature ITs call {@link #reset()} in
 * {@code @BeforeEach} or {@code @AfterEach}.
 */
@Component
public class TestDataReset {

    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;
    private final S3Client s3;
    private final String bucket;
    private final FanoutBarrier barrier;

    public TestDataReset(JdbcTemplate jdbc, StringRedisTemplate redis, S3Client s3,
            @Value("${app.s3.bucket}") String bucket, FanoutBarrier barrier) {
        this.barrier = barrier;
        this.jdbc = jdbc;
        this.redis = redis;
        this.s3 = s3;
        this.bucket = bucket;
    }

    /**
     * Waits for the outbox relay and the fan-out consumer to go idle (a fan-out still running would write into
     * Redis after the flush), then deletes everything that is not seed data, restores the seed users' fields,
     * flushes Redis and empties the {@code originals/} and {@code renditions/} prefixes of the media bucket.
     */
    @Transactional
    public void reset() {
        barrier.awaitIdle();
        deleteBucketObjects("originals/");
        deleteBucketObjects("renditions/");
        jdbc.update("DELETE FROM outbox_events");
        jdbc.update("DELETE FROM post_likes");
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

    private void deleteBucketObjects(String prefix) {
        s3.listObjectsV2Paginator(r -> r.bucket(bucket).prefix(prefix)).contents().stream()
                .map(o -> ObjectIdentifier.builder().key(o.key()).build())
                .forEach(id -> s3.deleteObject(r -> r.bucket(bucket).key(id.key())));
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
