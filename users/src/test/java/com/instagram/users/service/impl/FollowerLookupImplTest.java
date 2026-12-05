package com.instagram.users.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.instagram.users.dao.repository.FollowQueryRepository;

class FollowerLookupImplTest {

    private final FollowQueryRepository queries = mock(FollowQueryRepository.class);
    private final FollowerLookupImpl lookup = new FollowerLookupImpl(queries);
    private final UUID followee = UUID.randomUUID();

    @Test
    void passesTheKeysetPositionAndLimitThroughAndKeepsTheOrder() {
        UUID after = UUID.randomUUID();
        List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        when(queries.findFollowerIds(followee, after, 500)).thenReturn(ids);

        assertThat(lookup.findFollowerIds(followee, after, 500)).containsExactlyElementsOf(ids);
    }

    @Test
    void firstPageHasNoPosition() {
        lookup.findFollowerIds(followee, null, 10);

        verify(queries).findFollowerIds(followee, null, 10);
    }

    @Test
    void limitIsCappedAt1000() {
        lookup.findFollowerIds(followee, null, 5000);

        verify(queries).findFollowerIds(followee, null, 1000);
    }

    @Test
    void limitBelowOneIsRejected() {
        assertThatThrownBy(() -> lookup.findFollowerIds(followee, null, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
