package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

import com.jayway.jsonpath.JsonPath;

/** Follow, unfollow and list calls for the follow ITs, plus the counter consistency check. */
public class FollowHelper {

    private final AuthHelper auth;
    private final JdbcTemplate jdbc;

    public FollowHelper(AuthHelper auth, JdbcTemplate jdbc) {
        this.auth = auth;
        this.jdbc = jdbc;
    }

    /**
     * One page of a followers or following list.
     *
     * @param usernames usernames in response order
     * @param ids user ids in response order
     * @param nextCursor the next cursor, or null on the last page
     */
    public record FollowPage(List<String> usernames, List<String> ids, String nextCursor) {
    }

    /**
     * Calls {@code POST /v1/users/{userId}/follow}.
     *
     * @param token the caller's token
     * @param userId the user to follow
     * @return the response spec
     */
    public ResponseSpec follow(String token, UUID userId) {
        return auth.post("/v1/users/" + userId + "/follow", "{}", token);
    }

    /**
     * Calls {@code DELETE /v1/users/{userId}/follow}.
     *
     * @param token the caller's token
     * @param userId the user to unfollow
     * @return the response spec
     */
    public ResponseSpec unfollow(String token, UUID userId) {
        return auth.delete("/v1/users/" + userId + "/follow", token);
    }

    /**
     * Calls {@code GET /v1/users/{userId}/followers}.
     *
     * @param token the caller's token
     * @param userId the user whose followers are listed
     * @param limit the page size, or null for the default
     * @param cursor the cursor, or null for the first page
     * @return the response spec
     */
    public ResponseSpec followers(String token, UUID userId, Integer limit, String cursor) {
        return auth.get(listPath(userId, "followers", limit, cursor), token);
    }

    /**
     * Calls {@code GET /v1/users/{userId}/following}.
     *
     * @param token the caller's token
     * @param userId the user whose following list is read
     * @param limit the page size, or null for the default
     * @param cursor the cursor, or null for the first page
     * @return the response spec
     */
    public ResponseSpec following(String token, UUID userId, Integer limit, String cursor) {
        return auth.get(listPath(userId, "following", limit, cursor), token);
    }

    /**
     * Expects a {@code 200} and parses the list body.
     *
     * @param response the response of a followers or following call
     * @return the parsed page
     */
    public FollowPage page(ResponseSpec response) {
        String body = response.expectStatus().isOk().returnResult(String.class).getResponseBody();
        return new FollowPage(JsonPath.read(body, "$.users[*].username"), JsonPath.read(body, "$.users[*].id"),
                JsonPath.read(body, "$.nextCursor"));
    }

    /** Fails if any user's counters differ from the real number of rows in {@code follows}. */
    public void assertCountersMatchFollows() {
        List<String> drifted = jdbc.queryForList("""
                SELECT u.username FROM users u
                WHERE u.follower_count <> (SELECT count(*) FROM follows WHERE followee_id = u.id)
                   OR u.following_count <> (SELECT count(*) FROM follows WHERE follower_id = u.id)
                ORDER BY u.username""", String.class);
        assertThat(drifted).as("users whose counters differ from the follows rows").isEmpty();
    }

    /** Sets every user's counters from the real {@code follows} rows; for tests that insert follows with SQL. */
    public void recomputeCounters() {
        jdbc.update("""
                UPDATE users u SET follower_count = (SELECT count(*) FROM follows WHERE followee_id = u.id),
                                   following_count = (SELECT count(*) FROM follows WHERE follower_id = u.id)""");
    }

    private static String listPath(UUID userId, String kind, Integer limit, String cursor) {
        StringBuilder path = new StringBuilder("/v1/users/%s/%s?".formatted(userId, kind));
        if (limit != null) {
            path.append("limit=").append(limit).append('&');
        }
        if (cursor != null) {
            path.append("cursor=").append(cursor).append('&');
        }
        return path.toString();
    }
}
