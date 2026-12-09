package com.instagram.posts.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.annotation.Transactional;

import com.instagram.common.exception.NotFoundException;
import com.instagram.posts.dao.entity.PostStatus;
import com.instagram.posts.dao.repository.PostLikeWriteRepository;
import com.instagram.posts.dao.repository.PostRepository;

class PostLikeServiceImplTest {

    private final PostRepository posts = mock(PostRepository.class);
    private final PostLikeWriteRepository likes = mock(PostLikeWriteRepository.class);
    private final UUID ann = UUID.randomUUID();
    private final UUID postId = UUID.randomUUID();
    private PostLikeServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new PostLikeServiceImpl(posts, likes);
        when(posts.existsByIdAndStatus(postId, PostStatus.PUBLISHED)).thenReturn(true);
    }

    @Test
    void likeActivatesThenIncrementsWhenARowChanged() {
        when(likes.activate(postId, ann)).thenReturn(1);

        assertThat(service.like(ann, postId).liked()).isTrue();

        InOrder order = inOrder(likes);
        order.verify(likes).activate(postId, ann);
        order.verify(likes).incrementLikeCount(postId);
    }

    @Test
    void likeDoesNotTouchTheCounterWhenAlreadyLiked() {
        when(likes.activate(postId, ann)).thenReturn(0);

        assertThat(service.like(ann, postId).liked()).isTrue();

        verify(likes, never()).incrementLikeCount(any());
    }

    @Test
    void unlikeDeactivatesThenDecrementsWhenARowChanged() {
        when(likes.deactivate(postId, ann)).thenReturn(1);

        assertThat(service.unlike(ann, postId).liked()).isFalse();

        InOrder order = inOrder(likes);
        order.verify(likes).deactivate(postId, ann);
        order.verify(likes).decrementLikeCount(postId);
    }

    @Test
    void unlikeIsANoOpWhenNothingWasLiked() {
        when(likes.deactivate(postId, ann)).thenReturn(0);

        assertThat(service.unlike(ann, postId).liked()).isFalse();

        verify(likes, never()).decrementLikeCount(any());
    }

    @Test
    void bothThrowNotFoundForAMissingOrUnpublishedPost() {
        UUID other = UUID.randomUUID();
        when(posts.existsByIdAndStatus(other, PostStatus.PUBLISHED)).thenReturn(false);

        assertThatThrownBy(() -> service.like(ann, other)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.unlike(ann, other)).isInstanceOf(NotFoundException.class);
        verifyNoInteractions(likes);
    }

    @Test
    void bothMethodsAreTransactional() throws NoSuchMethodException {
        assertThat(PostLikeServiceImpl.class.getMethod("like", UUID.class, UUID.class)
                .isAnnotationPresent(Transactional.class)).isTrue();
        assertThat(PostLikeServiceImpl.class.getMethod("unlike", UUID.class, UUID.class)
                .isAnnotationPresent(Transactional.class)).isTrue();
    }
}
