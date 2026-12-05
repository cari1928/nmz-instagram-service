package com.instagram.users.service;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** Read-only follow checks for other modules (the feed filters out authors the caller no longer follows). */
public interface FollowingLookup {

    /**
     * Picks the candidates the follower follows, with one query for the whole batch.
     *
     * @param followerId the follower
     * @param candidateIds users to check
     * @return the candidates the follower follows; empty when there are no candidates
     */
    Set<UUID> findFollowedAmong(UUID followerId, Collection<UUID> candidateIds);
}
