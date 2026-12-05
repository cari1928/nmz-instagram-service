package com.instagram.users.dto;

import java.util.List;

/**
 * One page of followers or following, newest follow first.
 *
 * @param users the users on this page
 * @param nextCursor opaque cursor for the next page, or null on the last page
 */
public record FollowListResponse(List<FollowUserItem> users, String nextCursor) {
}
