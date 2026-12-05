package com.instagram.posts.service.helpers;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.instagram.posts.dao.entity.PostStatus;
import com.instagram.posts.dto.CachedPost;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cache-aside helper for posts: Redis HASH {@code post:{postId}} with a 10 minute TTL. Redis errors are logged and
 * swallowed, so a cache failure looks like a miss and never fails the request.
 */
@Component
public class PostCache {

    static final Duration TTL = Duration.ofMinutes(10);

    private static final Logger LOG = LoggerFactory.getLogger(PostCache.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() {
    };

    private final StringRedisTemplate redis;

    public PostCache(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * Reads a cached post.
     *
     * @param postId the post id
     * @return the cached post, or empty on a miss or a Redis failure
     */
    public Optional<CachedPost> get(UUID postId) {
        try {
            Map<Object, Object> hash = redis.opsForHash().entries(key(postId));
            if (hash.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new CachedPost(UUID.fromString((String) hash.get("authorId")),
                    (String) hash.get("caption"), PostStatus.valueOf((String) hash.get("status")),
                    Instant.parse((String) hash.get("createdAt")),
                    JSON.readValue((String) hash.get("renditions"), STRING_MAP)));
        } catch (RuntimeException e) {
            LOG.warn("Post cache read failed for {}", postId, e);
            return Optional.empty();
        }
    }

    /**
     * Stores a post with the 10 minute TTL. A null caption is not stored (a HASH cannot hold null).
     *
     * @param postId the post id
     * @param post the data to cache
     */
    public void put(UUID postId, CachedPost post) {
        try {
            Map<String, String> fields = new HashMap<>();
            fields.put("authorId", post.authorId().toString());
            fields.put("status", post.status().name());
            fields.put("createdAt", post.createdAt().toString());
            fields.put("renditions", JSON.writeValueAsString(post.renditions()));
            if (post.caption() != null) {
                fields.put("caption", post.caption());
            }
            redis.opsForHash().putAll(key(postId), fields);
            redis.expire(key(postId), TTL);
        } catch (RuntimeException e) {
            LOG.warn("Post cache write failed for {}", postId, e);
        }
    }

    /**
     * Removes a cached post; call after any write that changes it.
     *
     * @param postId the post id
     */
    public void evict(UUID postId) {
        try {
            redis.delete(key(postId));
        } catch (RuntimeException e) {
            LOG.warn("Post cache evict failed for {}", postId, e);
        }
    }

    private static String key(UUID postId) {
        return "post:" + postId;
    }
}
