package com.instagram.users.service.impl;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.instagram.users.dao.repository.FollowRepository;
import com.instagram.users.service.FollowingLookup;

@Service
public class FollowingLookupImpl implements FollowingLookup {

    private final FollowRepository follows;

    public FollowingLookupImpl(FollowRepository follows) {
        this.follows = follows;
    }

    @Override
    public Set<UUID> findFollowedAmong(UUID followerId, Collection<UUID> candidateIds) {
        return candidateIds.isEmpty() ? Set.of() : follows.findFollowedAmong(followerId, candidateIds);
    }
}
