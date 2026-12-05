package com.instagram.users.service.impl;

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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import com.instagram.common.exception.BadRequestException;
import com.instagram.common.exception.NotFoundException;
import com.instagram.users.dao.repository.FollowQueryRepository;
import com.instagram.users.dao.repository.FollowWriteRepository;
import com.instagram.users.dao.repository.UserRepository;
import com.instagram.users.dto.FollowResponse;
import com.instagram.users.service.helpers.UserProfileCache;

class FollowServiceImplTest {

    private static final UUID LOW = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID HIGH = UUID.fromString("00000000-0000-4000-8000-000000000009");

    private final UserRepository users = mock(UserRepository.class);
    private final FollowWriteRepository writes = mock(FollowWriteRepository.class);
    private final UserProfileCache cache = mock(UserProfileCache.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    private final FollowServiceImpl service = new FollowServiceImpl(users, writes, mock(FollowQueryRepository.class), cache,
            new TransactionTemplate(txManager));

    @BeforeEach
    void setUp() {
        TransactionStatus status = new SimpleTransactionStatus();
        when(txManager.getTransaction(any())).thenReturn(status);
        when(users.existsById(any())).thenReturn(true);
    }

    @Test
    void followingYourselfIsABadRequestAndTouchesNothing() {
        assertThatThrownBy(() -> service.follow(LOW, LOW)).isInstanceOf(BadRequestException.class);

        verifyNoInteractions(users, writes, cache, txManager);
    }

    @Test
    void unknownTargetIsNotFoundAndTouchesNothing() {
        when(users.existsById(HIGH)).thenReturn(false);

        assertThatThrownBy(() -> service.follow(LOW, HIGH)).isInstanceOf(NotFoundException.class);

        verifyNoInteractions(writes, cache, txManager);
    }

    @Test
    void newFollowIncrementsBothCountersAndReturnsTrue() {
        when(writes.insertIfAbsent(LOW, HIGH)).thenReturn(1);

        FollowResponse response = service.follow(LOW, HIGH);

        assertThat(response.following()).isTrue();
        verify(writes).incrementFollowingCount(LOW);
        verify(writes).incrementFollowerCount(HIGH);
    }

    @Test
    void alreadyFollowingIsNotAnErrorAndLeavesCountersAlone() {
        when(writes.insertIfAbsent(LOW, HIGH)).thenReturn(0);

        FollowResponse response = service.follow(LOW, HIGH);

        assertThat(response.following()).isTrue();
        verify(writes, never()).incrementFollowerCount(any());
        verify(writes, never()).incrementFollowingCount(any());
        verify(cache, never()).evict(any());
    }

    @Test
    void counterUpdatesRunInAscendingUserIdOrderWhenFollowerIsLower() {
        when(writes.insertIfAbsent(LOW, HIGH)).thenReturn(1);

        service.follow(LOW, HIGH);

        InOrder order = inOrder(writes);
        order.verify(writes).incrementFollowingCount(LOW);
        order.verify(writes).incrementFollowerCount(HIGH);
    }

    @Test
    void counterUpdatesRunInAscendingUserIdOrderWhenFolloweeIsLower() {
        when(writes.insertIfAbsent(HIGH, LOW)).thenReturn(1);

        service.follow(HIGH, LOW);

        InOrder order = inOrder(writes);
        order.verify(writes).incrementFollowerCount(LOW);
        order.verify(writes).incrementFollowingCount(HIGH);
    }

    @Test
    void bothCachesAreEvictedOnlyAfterTheTransactionCommits() {
        when(writes.insertIfAbsent(LOW, HIGH)).thenReturn(1);

        service.follow(LOW, HIGH);

        InOrder order = inOrder(writes, txManager, cache);
        order.verify(writes).incrementFollowerCount(HIGH);
        order.verify(txManager).commit(any());
        order.verify(cache).evict(LOW);
        order.verify(cache).evict(HIGH);
    }

    @Test
    void foreignKeyViolationIsNotFoundAndRollsBackWithoutEvicting() {
        when(writes.insertIfAbsent(LOW, HIGH)).thenThrow(new DataIntegrityViolationException("fk"));

        assertThatThrownBy(() -> service.follow(LOW, HIGH)).isInstanceOf(NotFoundException.class);

        verify(txManager).rollback(any());
        verify(cache, never()).evict(any());
    }

    @Test
    void unfollowingYourselfIsABadRequestAndTouchesNothing() {
        assertThatThrownBy(() -> service.unfollow(LOW, LOW)).isInstanceOf(BadRequestException.class);

        verifyNoInteractions(users, writes, cache, txManager);
    }

    @Test
    void unfollowingAnUnknownTargetIsNotFoundAndTouchesNothing() {
        when(users.existsById(HIGH)).thenReturn(false);

        assertThatThrownBy(() -> service.unfollow(LOW, HIGH)).isInstanceOf(NotFoundException.class);

        verifyNoInteractions(writes, cache, txManager);
    }

    @Test
    void unfollowDecrementsBothCountersAndReturnsFalse() {
        when(writes.deleteIfPresent(LOW, HIGH)).thenReturn(1);

        FollowResponse response = service.unfollow(LOW, HIGH);

        assertThat(response.following()).isFalse();
        verify(writes).decrementFollowingCount(LOW);
        verify(writes).decrementFollowerCount(HIGH);
        verify(writes, never()).incrementFollowerCount(any());
        verify(writes, never()).insertIfAbsent(any(), any());
    }

    @Test
    void unfollowingSomeoneNotFollowedIsNotAnErrorAndLeavesCountersAlone() {
        when(writes.deleteIfPresent(LOW, HIGH)).thenReturn(0);

        FollowResponse response = service.unfollow(LOW, HIGH);

        assertThat(response.following()).isFalse();
        verify(writes, never()).decrementFollowerCount(any());
        verify(writes, never()).decrementFollowingCount(any());
        verify(cache, never()).evict(any());
    }

    @Test
    void unfollowDecrementsInAscendingUserIdOrderInBothDirections() {
        when(writes.deleteIfPresent(LOW, HIGH)).thenReturn(1);
        when(writes.deleteIfPresent(HIGH, LOW)).thenReturn(1);

        service.unfollow(LOW, HIGH);
        InOrder lowFollows = inOrder(writes);
        lowFollows.verify(writes).decrementFollowingCount(LOW);
        lowFollows.verify(writes).decrementFollowerCount(HIGH);

        service.unfollow(HIGH, LOW);
        InOrder highFollows = inOrder(writes);
        highFollows.verify(writes).decrementFollowerCount(LOW);
        highFollows.verify(writes).decrementFollowingCount(HIGH);
    }

    @Test
    void unfollowEvictsBothCachesOnlyAfterTheCommit() {
        when(writes.deleteIfPresent(LOW, HIGH)).thenReturn(1);

        service.unfollow(LOW, HIGH);

        InOrder order = inOrder(writes, txManager, cache);
        order.verify(writes).decrementFollowerCount(HIGH);
        order.verify(txManager).commit(any());
        order.verify(cache).evict(LOW);
        order.verify(cache).evict(HIGH);
    }
}
