package com.instagram.users.service.impl;

import java.util.List;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.instagram.common.exception.BadRequestException;
import com.instagram.common.exception.NotFoundException;
import com.instagram.common.utilities.PageCursor;
import com.instagram.users.dao.repository.FollowListRow;
import com.instagram.users.dao.repository.FollowQueryRepository;
import com.instagram.users.dao.repository.FollowWriteRepository;
import com.instagram.users.dao.repository.UserRepository;
import com.instagram.users.dto.FollowListResponse;
import com.instagram.users.dto.FollowResponse;
import com.instagram.users.dto.FollowUserItem;
import com.instagram.users.service.FollowService;
import com.instagram.users.service.helpers.UserProfileCache;

@Service
public class FollowServiceImpl implements FollowService {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 50;

    private final UserRepository users;
    private final FollowWriteRepository writes;
    private final FollowQueryRepository queries;
    private final UserProfileCache cache;
    private final TransactionTemplate transaction;

    public FollowServiceImpl(UserRepository users, FollowWriteRepository writes, FollowQueryRepository queries,
            UserProfileCache cache, TransactionTemplate transaction) {
        this.users = users;
        this.writes = writes;
        this.queries = queries;
        this.cache = cache;
        this.transaction = transaction;
    }

    @Override
    public FollowResponse follow(UUID followerId, UUID followeeId) {
        change(followerId, followeeId, true);
        return new FollowResponse(true);
    }

    @Override
    public FollowResponse unfollow(UUID followerId, UUID followeeId) {
        change(followerId, followeeId, false);
        return new FollowResponse(false);
    }

    @Override
    public FollowListResponse listFollowers(UUID userId, String cursor, Integer limit) {
        return list(userId, cursor, limit, queries::findFollowers);
    }

    @Override
    public FollowListResponse listFollowing(UUID userId, String cursor, Integer limit) {
        return list(userId, cursor, limit, queries::findFollowing);
    }

    // The transaction is a TransactionTemplate (not @Transactional) so the cache eviction clearly runs after the
    // commit: evicting earlier would let a concurrent reader re-cache the old counters.
    private void change(UUID followerId, UUID followeeId, boolean follow) {
        if (followerId.equals(followeeId)) {
            throw new BadRequestException(follow ? "You cannot follow yourself" : "You cannot unfollow yourself");
        }
        if (!users.existsById(followeeId)) {
            throw new NotFoundException("User " + followeeId + " does not exist");
        }
        boolean changed;
        try {
            changed = Boolean.TRUE.equals(transaction.execute(status -> apply(followerId, followeeId, follow)));
        } catch (DataIntegrityViolationException e) {
            // the target was deleted between the existence check and the write
            throw new NotFoundException("User " + followeeId + " does not exist");
        }
        if (changed) {
            cache.evict(followerId);
            cache.evict(followeeId);
        }
    }

    private boolean apply(UUID followerId, UUID followeeId, boolean follow) {
        int rows = follow ? writes.insertIfAbsent(followerId, followeeId) : writes.deleteIfPresent(followerId, followeeId);
        if (rows == 0) {
            return false;
        }
        Runnable followerCount = () -> {
            if (follow) {
                writes.incrementFollowerCount(followeeId);
            } else {
                writes.decrementFollowerCount(followeeId);
            }
        };
        Runnable followingCount = () -> {
            if (follow) {
                writes.incrementFollowingCount(followerId);
            } else {
                writes.decrementFollowingCount(followerId);
            }
        };
        // always touch the lower user id first, so concurrent follows and unfollows of a pair cannot deadlock
        if (followerId.compareTo(followeeId) < 0) {
            followingCount.run();
            followerCount.run();
        } else {
            followerCount.run();
            followingCount.run();
        }
        return true;
    }

    private FollowListResponse list(UUID userId, String cursor, Integer limit, PageQuery query) {
        int pageSize = pageSize(limit);
        PageCursor after = cursor == null || cursor.isBlank() ? null : PageCursor.decode(cursor);
        if (!users.existsById(userId)) {
            throw new NotFoundException("User " + userId + " does not exist");
        }
        // one extra row tells whether there is a next page
        List<FollowListRow> rows = query.find(userId, after, pageSize + 1);
        boolean hasNext = rows.size() > pageSize;
        List<FollowListRow> page = hasNext ? rows.subList(0, pageSize) : rows;
        List<FollowUserItem> items = page.stream()
                .map(row -> new FollowUserItem(row.userId(), row.username(), null)).toList();
        String nextCursor = hasNext
                ? new PageCursor(page.get(page.size() - 1).followedAtMs(), page.get(page.size() - 1).userId()).encode()
                : null;
        return new FollowListResponse(items, nextCursor);
    }

    private static int pageSize(Integer limit) {
        if (limit == null) {
            return DEFAULT_PAGE_SIZE;
        }
        if (limit < 1) {
            throw new BadRequestException("limit must be at least 1");
        }
        return Math.min(limit, MAX_PAGE_SIZE);
    }

    @FunctionalInterface
    private interface PageQuery {
        List<FollowListRow> find(UUID userId, PageCursor after, int limit);
    }
}
