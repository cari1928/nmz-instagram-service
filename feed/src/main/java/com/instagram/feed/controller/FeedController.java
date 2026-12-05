package com.instagram.feed.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.instagram.common.security.AuthenticatedUser;
import com.instagram.feed.dto.FeedResponse;
import com.instagram.feed.service.FeedService;

@RestController
@RequestMapping("/v1/feed")
public class FeedController {

    private final FeedService feedService;

    public FeedController(FeedService feedService) {
        this.feedService = feedService;
    }

    /**
     * Reads the caller's feed, newest first.
     *
     * @param caller the authenticated user
     * @param cursor opaque cursor of the previous page, optional
     * @param limit page size, default 20, capped at 50
     * @return 200 with the page and the next cursor; a page may be short and still have a cursor
     */
    @GetMapping
    public ResponseEntity<FeedResponse> getFeed(@AuthenticationPrincipal AuthenticatedUser caller,
            @RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
        return ResponseEntity.ok(feedService.getFeed(caller.userId(), cursor, limit));
    }
}
