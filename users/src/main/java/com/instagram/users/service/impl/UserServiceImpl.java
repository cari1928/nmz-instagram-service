package com.instagram.users.service.impl;

import java.util.UUID;

import org.springframework.stereotype.Service;

import com.instagram.common.exception.NotFoundException;
import com.instagram.users.dao.entity.FollowId;
import com.instagram.users.dao.entity.User;
import com.instagram.users.dao.repository.FollowRepository;
import com.instagram.users.dao.repository.UserRepository;
import com.instagram.users.dto.PublicProfile;
import com.instagram.users.dto.UpdateProfileRequest;
import com.instagram.users.dto.UserMeResponse;
import com.instagram.users.dto.UserProfileResponse;
import com.instagram.users.service.UserService;
import com.instagram.users.service.helpers.UserMapper;
import com.instagram.users.service.helpers.UserProfileCache;

@Service
public class UserServiceImpl implements UserService {

    private final UserRepository users;
    private final FollowRepository follows;
    private final UserProfileCache cache;
    private final UserMapper mapper;

    public UserServiceImpl(UserRepository users, FollowRepository follows, UserProfileCache cache,
            UserMapper mapper) {
        this.users = users;
        this.follows = follows;
        this.cache = cache;
        this.mapper = mapper;
    }

    @Override
    public UserMeResponse getMe(UUID callerId) {
        return mapper.toMe(find(callerId));
    }

    @Override
    public UserProfileResponse getProfile(UUID viewerId, UUID userId) {
        PublicProfile profile = cache.get(userId).orElseGet(() -> loadAndCache(userId));
        boolean followedByViewer = follows.existsById(new FollowId(viewerId, userId));
        return mapper.toResponse(profile, followedByViewer);
    }

    // Deliberately not @Transactional: the update must be committed before the cache entry is evicted,
    // otherwise a concurrent read could re-cache the old row.
    @Override
    public UserMeResponse updateMe(UUID callerId, UpdateProfileRequest request) {
        User user = find(callerId);
        if (request.fullName() != null) {
            user.setFullName(blankToNull(request.fullName()));
        }
        if (request.bio() != null) {
            user.setBio(blankToNull(request.bio()));
        }
        User saved = users.save(user);
        cache.evict(callerId);
        return mapper.toMe(saved);
    }

    private PublicProfile loadAndCache(UUID userId) {
        PublicProfile profile = mapper.toPublic(find(userId));
        cache.put(profile);
        return profile;
    }

    private User find(UUID userId) {
        return users.findById(userId).orElseThrow(() -> new NotFoundException("User " + userId + " does not exist"));
    }

    private static String blankToNull(String value) {
        return value.isEmpty() ? null : value;
    }
}
