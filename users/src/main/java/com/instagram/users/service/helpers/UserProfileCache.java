package com.instagram.users.service.helpers;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.instagram.users.dto.PublicProfile;

/**
 * Cache-aside helper for public profiles: Redis HASH {@code user:{id}} with a 10 minute TTL. Public so the follow
 * tickets can evict profiles when counters change. Redis errors are logged and swallowed: a cache failure must never
 * fail the request.
 */
@Component
public class UserProfileCache {

    static final Duration TTL = Duration.ofMinutes(10);

    private static final Logger LOG = LoggerFactory.getLogger(UserProfileCache.class);

    private final StringRedisTemplate redis;

    public UserProfileCache(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * Reads a cached profile.
     *
     * @param userId the user id
     * @return the profile, or empty on a miss or a Redis failure
     */
    public Optional<PublicProfile> get(UUID userId) {
        try {
            Map<Object, Object> hash = redis.opsForHash().entries(key(userId));
            if (hash.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new PublicProfile(userId, (String) hash.get("username"), (String) hash.get("fullName"),
                    (String) hash.get("bio"), null, Integer.parseInt((String) hash.get("followerCount")),
                    Integer.parseInt((String) hash.get("followingCount"))));
        } catch (RuntimeException e) {
            LOG.warn("Profile cache read failed for {}", userId, e);
            return Optional.empty();
        }
    }

    /**
     * Stores a profile with the 10 minute TTL. Null fields are not stored (a HASH cannot hold null).
     *
     * @param profile the profile to cache
     */
    public void put(PublicProfile profile) {
        try {
            Map<String, String> fields = new HashMap<>();
            fields.put("username", profile.username());
            fields.put("followerCount", String.valueOf(profile.followerCount()));
            fields.put("followingCount", String.valueOf(profile.followingCount()));
            if (profile.fullName() != null) {
                fields.put("fullName", profile.fullName());
            }
            if (profile.bio() != null) {
                fields.put("bio", profile.bio());
            }
            redis.opsForHash().putAll(key(profile.id()), fields);
            redis.expire(key(profile.id()), TTL);
        } catch (RuntimeException e) {
            LOG.warn("Profile cache write failed for {}", profile.id(), e);
        }
    }

    /**
     * Removes a cached profile; call after any write that changes it.
     *
     * @param userId the user id
     */
    public void evict(UUID userId) {
        try {
            redis.delete(key(userId));
        } catch (RuntimeException e) {
            LOG.warn("Profile cache evict failed for {}", userId, e);
        }
    }

    private static String key(UUID userId) {
        return "user:" + userId;
    }
}
