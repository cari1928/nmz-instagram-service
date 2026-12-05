package com.instagram.users.service.impl;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.instagram.users.dao.repository.FollowQueryRepository;
import com.instagram.users.service.FollowerLookup;

@Service
public class FollowerLookupImpl implements FollowerLookup {

    private final FollowQueryRepository queries;

    public FollowerLookupImpl(FollowQueryRepository queries) {
        this.queries = queries;
    }

    @Override
    public List<UUID> findFollowerIds(UUID followeeId, UUID afterFollowerId, int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be at least 1");
        }
        return queries.findFollowerIds(followeeId, afterFollowerId, Math.min(limit, MAX_LIMIT));
    }
}
