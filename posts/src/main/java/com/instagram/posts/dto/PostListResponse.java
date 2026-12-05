package com.instagram.posts.dto;

import java.util.List;

/**
 * A page of posts.
 *
 * @param items the posts, newest first
 * @param nextCursor opaque cursor of the next page, null on the last page
 */
public record PostListResponse(List<PostListItem> items, String nextCursor) {
}
