package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

import com.instagram.it.SeedUsers.SeedUser;

/** Like and unlike calls for the like ITs, plus row and counter checks. */
public class LikeHelper {

    private final AuthHelper auth;
    private final JdbcTemplate jdbc;

    public LikeHelper(AuthHelper auth, JdbcTemplate jdbc) {
        this.auth = auth;
        this.jdbc = jdbc;
    }

    /**
     * Calls {@code POST /v1/posts/{postId}/like}.
     *
     * @param token the caller's token
     * @param postId the post id (a string so malformed ids can be tested)
     * @return the response spec
     */
    public ResponseSpec like(String token, String postId) {
        return auth.post("/v1/posts/" + postId + "/like", "{}", token);
    }

    /**
     * Calls {@code DELETE /v1/posts/{postId}/like}.
     *
     * @param token the caller's token
     * @param postId the post id (a string so malformed ids can be tested)
     * @return the response spec
     */
    public ResponseSpec unlike(String token, String postId) {
        return auth.delete("/v1/posts/" + postId + "/like", token);
    }

    public int likeCount(UUID postId) {
        return jdbc.queryForObject("SELECT like_count FROM posts WHERE id = ?", Integer.class, postId);
    }

    public int activeRows(UUID postId, SeedUser user) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM post_likes WHERE post_id = ? AND user_id = ? AND deleted_at IS NULL",
                Integer.class, postId, user.id());
    }

    public int totalRows(UUID postId, SeedUser user) {
        return jdbc.queryForObject("SELECT count(*) FROM post_likes WHERE post_id = ? AND user_id = ?",
                Integer.class, postId, user.id());
    }

    /** Fails if any post's counter differs from its number of active likes. */
    public void assertCountersMatchLikes() {
        List<UUID> drifted = jdbc.queryForList("""
                SELECT p.id FROM posts p
                WHERE p.like_count <> (SELECT count(*) FROM post_likes l WHERE l.post_id = p.id AND l.deleted_at IS NULL)
                """, UUID.class);
        assertThat(drifted).as("posts whose like_count differs from the active like rows").isEmpty();
    }
}
