package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.instagram.users.service.FollowerLookup;

class FollowerLookupIT extends AbstractIT {

    @Autowired
    private FollowerLookup lookup;

    /** Runs before {@code AbstractIT.resetData} (subclass {@code @AfterEach} methods run first). */
    @AfterEach
    void countersMatchTheFollowRows() {
        follows.assertCountersMatchFollows();
    }

    @Test
    void walksAnnsFollowersInAscendingIdOrder() {
        UUID ann = SeedUsers.ANN.id();

        List<UUID> first = lookup.findFollowerIds(ann, null, 2);
        List<UUID> second = lookup.findFollowerIds(ann, first.get(1), 2);
        List<UUID> third = lookup.findFollowerIds(ann, second.get(1), 2);

        assertThat(first).containsExactly(SeedUsers.BOB.id(), SeedUsers.CARA.id());
        assertThat(second).containsExactly(SeedUsers.DAN.id(), SeedUsers.FINN.id());
        assertThat(third).isEmpty();
    }

    @Test
    void aUserWithoutFollowersAndAnUnknownUserGiveEmptyLists() {
        assertThat(lookup.findFollowerIds(SeedUsers.EVE.id(), null, 10)).isEmpty();
        assertThat(lookup.findFollowerIds(UUID.randomUUID(), null, 10)).isEmpty();
    }

    @Test
    void aHugeLimitIsCappedAt1000AndPagesCoverEveryFollowerOnce() {
        new BulkFollowers(jdbc).addFollowers(SeedUsers.ANN.id(), 1005);
        UUID ann = SeedUsers.ANN.id();

        List<UUID> firstPage = lookup.findFollowerIds(ann, null, 5000);
        assertThat(firstPage).hasSize(1000).doesNotHaveDuplicates();
        // Postgres orders uuids bytewise; the canonical lowercase hex string sorts the same way
        assertThat(firstPage.stream().map(UUID::toString).toList()).isSorted();

        List<UUID> all = new ArrayList<>(firstPage);
        UUID last = firstPage.get(firstPage.size() - 1);
        List<UUID> page;
        while (!(page = lookup.findFollowerIds(ann, last, 1000)).isEmpty()) {
            all.addAll(page);
            last = page.get(page.size() - 1);
        }
        assertThat(all).hasSize(1009).doesNotHaveDuplicates();
        assertThat(new HashSet<>(all)).contains(SeedUsers.BOB.id(), SeedUsers.CARA.id(), SeedUsers.DAN.id(),
                SeedUsers.FINN.id());
    }
}
