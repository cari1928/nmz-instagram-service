package com.instagram.feed.dto;

import java.util.List;

import com.instagram.posts.dto.PostListItem;

/**
 * A page of the feed. A page can be shorter than the limit (posts are filtered after they are read) and still have a
 * cursor.
 *
 * @param items the posts, newest first
 * @param nextCursor opaque cursor of the next page, null when the feed is exhausted
 */
public record FeedResponse(List<PostListItem> items, String nextCursor) {
}
