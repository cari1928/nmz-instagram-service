package com.instagram.it;

import java.util.ArrayList;
import java.util.List;

import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

import com.jayway.jsonpath.JsonPath;

/** Calls {@code GET /v1/feed} and walks its pages. */
public class FeedClient {

    private final AuthHelper auth;

    public FeedClient(AuthHelper auth) {
        this.auth = auth;
    }

    /**
     * One parsed page.
     *
     * @param body the raw JSON
     * @param postIds the post ids in response order
     * @param nextCursor the next cursor, or null
     */
    public record Page(String body, List<String> postIds, String nextCursor) {
    }

    /**
     * All pages of a walk.
     *
     * @param postIds every post id in order across the pages
     * @param pages the number of requests made
     */
    public record Walk(List<String> postIds, int pages) {
    }

    /**
     * Sends a request and returns the raw response, for error cases.
     *
     * @param token the access token, or null for none
     * @param query the query string without the leading {@code ?}, may be empty
     * @return the response spec
     */
    public ResponseSpec raw(String token, String query) {
        return auth.get("/v1/feed" + (query.isEmpty() ? "" : "?" + query), token);
    }

    /**
     * Reads one page and expects {@code 200}.
     *
     * @param token the access token
     * @param limit the page size, or null for the default
     * @param cursor the cursor, or null for the first page
     * @return the parsed page
     */
    public Page feed(String token, Integer limit, String cursor) {
        StringBuilder query = new StringBuilder();
        if (limit != null) {
            query.append("limit=").append(limit).append('&');
        }
        if (cursor != null) {
            query.append("cursor=").append(cursor);
        }
        String body = raw(token, query.toString()).expectStatus().isOk().returnResult(String.class).getResponseBody();
        return new Page(body, JsonPath.read(body, "$.items[*].postId"), JsonPath.read(body, "$.nextCursor"));
    }

    /**
     * Follows {@code nextCursor} until it is null.
     *
     * @param token the access token
     * @param limit the page size, or null for the default
     * @return every post id in order and the number of pages
     */
    public Walk walk(String token, Integer limit) {
        List<String> ids = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            Page page = feed(token, limit, cursor);
            ids.addAll(page.postIds());
            cursor = page.nextCursor();
            pages++;
        } while (cursor != null && pages < 100);
        return new Walk(ids, pages);
    }
}
