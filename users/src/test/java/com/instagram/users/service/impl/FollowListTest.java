package com.instagram.users.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionTemplate;

import com.instagram.common.exception.BadRequestException;
import com.instagram.common.exception.NotFoundException;
import com.instagram.common.utilities.PageCursor;
import com.instagram.users.dao.repository.FollowListRow;
import com.instagram.users.dao.repository.FollowQueryRepository;
import com.instagram.users.dao.repository.FollowWriteRepository;
import com.instagram.users.dao.repository.UserRepository;
import com.instagram.users.dto.FollowListResponse;
import com.instagram.users.service.helpers.UserProfileCache;

class FollowListTest {

    private final UserRepository users = mock(UserRepository.class);
    private final FollowQueryRepository queries = mock(FollowQueryRepository.class);
    private final FollowServiceImpl service = new FollowServiceImpl(users, mock(FollowWriteRepository.class), queries,
            mock(UserProfileCache.class), mock(TransactionTemplate.class));
    private final UUID userId = UUID.randomUUID();

    FollowListTest() {
        when(users.existsById(userId)).thenReturn(true);
    }

    @Test
    void defaultLimitIs20AndAskedForOneExtraRow() {
        when(queries.findFollowers(any(), any(), any(Integer.class))).thenReturn(List.of());

        service.listFollowers(userId, null, null);

        verify(queries).findFollowers(eq(userId), isNull(), eq(21));
    }

    @Test
    void limitAbove50IsCappedTo50() {
        when(queries.findFollowing(any(), any(), any(Integer.class))).thenReturn(List.of());

        service.listFollowing(userId, null, 500);

        verify(queries).findFollowing(eq(userId), isNull(), eq(51));
    }

    @Test
    void zeroOrNegativeLimitIsABadRequest() {
        assertThatThrownBy(() -> service.listFollowers(userId, null, 0)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.listFollowing(userId, null, -3)).isInstanceOf(BadRequestException.class);
        verifyNoInteractions(queries);
    }

    @Test
    void unknownUserIsNotFoundWithoutQueryingTheLists() {
        UUID ghost = UUID.randomUUID();
        when(users.existsById(ghost)).thenReturn(false);

        assertThatThrownBy(() -> service.listFollowers(ghost, null, null)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.listFollowing(ghost, null, null)).isInstanceOf(NotFoundException.class);
        verifyNoInteractions(queries);
    }

    @Test
    void invalidCursorIsABadRequest() {
        assertThatThrownBy(() -> service.listFollowers(userId, "garbage!", null))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(queries);
    }

    @Test
    void extraRowIsDroppedAndNextCursorEncodesTheLastReturnedRow() {
        List<FollowListRow> rows = rows(3); // limit 2 + 1 extra
        when(queries.findFollowers(eq(userId), isNull(), eq(3))).thenReturn(rows);

        FollowListResponse page = service.listFollowers(userId, null, 2);

        assertThat(page.users()).extracting("id").containsExactly(rows.get(0).userId(), rows.get(1).userId());
        assertThat(PageCursor.decode(page.nextCursor()))
                .isEqualTo(new PageCursor(rows.get(1).followedAtMs(), rows.get(1).userId()));
        assertThat(page.users()).allSatisfy(item -> assertThat(item.avatarUrl()).isNull());
    }

    @Test
    void fullButNotOverflowingPageHasNoNextCursor() {
        when(queries.findFollowing(eq(userId), isNull(), eq(3))).thenReturn(rows(2));

        FollowListResponse page = service.listFollowing(userId, null, 2);

        assertThat(page.users()).hasSize(2);
        assertThat(page.nextCursor()).isNull();
    }

    @Test
    void emptyResultIsAnEmptyListAndNoCursor() {
        when(queries.findFollowers(eq(userId), isNull(), eq(21))).thenReturn(List.of());

        FollowListResponse page = service.listFollowers(userId, null, null);

        assertThat(page.users()).isEmpty();
        assertThat(page.nextCursor()).isNull();
    }

    @Test
    void theDecodedCursorIsTheKeysetPositionPassedToTheRepository() {
        PageCursor position = new PageCursor(1796481969123L, UUID.randomUUID());
        when(queries.findFollowers(eq(userId), any(), eq(21))).thenReturn(List.of());

        service.listFollowers(userId, position.encode(), null);

        ArgumentCaptor<PageCursor> captured = ArgumentCaptor.forClass(PageCursor.class);
        verify(queries).findFollowers(eq(userId), captured.capture(), eq(21));
        assertThat(captured.getValue()).isEqualTo(position);
    }

    private static List<FollowListRow> rows(int count) {
        return IntStream.range(0, count)
                .mapToObj(i -> new FollowListRow(UUID.randomUUID(), "user" + i, 1_000_000L - i))
                .toList();
    }
}
