package com.instagram.users.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.instagram.users.dao.repository.FollowRepository;

class FollowingLookupImplTest {

    private final FollowRepository follows = mock(FollowRepository.class);
    private final FollowingLookupImpl lookup = new FollowingLookupImpl(follows);

    @Test
    void delegatesTheWholeBatchToOneQuery() {
        UUID me = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        when(follows.findFollowedAmong(me, List.of(a, b))).thenReturn(Set.of(a));

        assertThat(lookup.findFollowedAmong(me, List.of(a, b))).containsExactly(a);
    }

    @Test
    void noCandidatesMeansNoQuery() {
        assertThat(lookup.findFollowedAmong(UUID.randomUUID(), List.of())).isEmpty();
        verifyNoInteractions(follows);
    }
}
