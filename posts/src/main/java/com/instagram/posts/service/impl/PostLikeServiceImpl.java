package com.instagram.posts.service.impl;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.instagram.common.exception.NotFoundException;
import com.instagram.posts.dao.entity.PostStatus;
import com.instagram.posts.dao.repository.PostLikeWriteRepository;
import com.instagram.posts.dao.repository.PostRepository;
import com.instagram.posts.dto.LikeResponse;
import com.instagram.posts.service.PostLikeService;

@Service
public class PostLikeServiceImpl implements PostLikeService {

    private final PostRepository posts;
    private final PostLikeWriteRepository likes;

    public PostLikeServiceImpl(PostRepository posts, PostLikeWriteRepository likes) {
        this.posts = posts;
        this.likes = likes;
    }

    // The like row and the counter change in one transaction. The counter moves only when the conditional
    // statement reports a changed row, so concurrent duplicates cannot make it drift.
    @Override
    @Transactional
    public LikeResponse like(UUID callerId, UUID postId) {
        requirePublished(postId);
        if (likes.activate(postId, callerId) == 1) {
            likes.incrementLikeCount(postId);
        }
        return new LikeResponse(true);
    }

    @Override
    @Transactional
    public LikeResponse unlike(UUID callerId, UUID postId) {
        requirePublished(postId);
        if (likes.deactivate(postId, callerId) == 1) {
            likes.decrementLikeCount(postId);
        }
        return new LikeResponse(false);
    }

    private void requirePublished(UUID postId) {
        if (!posts.existsByIdAndStatus(postId, PostStatus.PUBLISHED)) {
            throw new NotFoundException("Post " + postId + " does not exist");
        }
    }
}
