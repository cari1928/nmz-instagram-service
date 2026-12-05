package com.instagram.users.service;

import java.util.List;
import java.util.UUID;

/** Internal follower paging for fan-out. A method call in the small version; the large-scale plan makes it an endpoint. */
public interface FollowerLookup {

    int MAX_LIMIT = 1000;

    /**
     * Returns one page of follower ids in ascending id order. Pass the last id received as
     * {@code afterFollowerId} to get the next page, and stop on a page shorter than {@code limit}.
     *
     * @param followeeId the user whose followers are listed
     * @param afterFollowerId last id of the previous page, or null for the first page
     * @param limit page size, capped at {@value #MAX_LIMIT}
     * @return follower ids, at most {@code limit}
     */
    List<UUID> findFollowerIds(UUID followeeId, UUID afterFollowerId, int limit);
}
