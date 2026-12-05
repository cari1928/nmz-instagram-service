package com.instagram.fanout.service.impl;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import com.instagram.fanout.dto.PostPublishedEvent;
import com.instagram.fanout.service.helpers.FanoutProperties;
import com.instagram.fanout.service.helpers.FeedStore;
import com.instagram.users.service.FollowerLookup;

class FanoutServiceImplTest {

    private static final Instant CREATED = Instant.parse("2026-12-05T10:00:00.123Z");

    private final FollowerLookup followers = mock(FollowerLookup.class);
    private final FeedStore feeds = mock(FeedStore.class);
    private final FanoutServiceImpl service = new FanoutServiceImpl(followers, feeds,
            new FanoutProperties("fanout", 3, 800, Duration.ofSeconds(1)));
    private final UUID author = UUID.randomUUID();
    private final UUID postId = UUID.randomUUID();
    private final PostPublishedEvent event = new PostPublishedEvent(postId, author, CREATED);

    private static List<UUID> ids(int n) {
        return IntStream.range(0, n).mapToObj(i -> UUID.randomUUID()).toList();
    }

    @Test
    void writesTheAuthorsFeedFirstWithTheEpochMillisScore() {
        when(followers.findFollowerIds(eq(author), isNull(), anyInt())).thenReturn(List.of());

        service.fanOut(event);

        InOrder order = inOrder(feeds, followers);
        order.verify(feeds).addAndTrim(List.of(author), postId, CREATED.toEpochMilli(), 800);
        order.verify(followers).findFollowerIds(author, null, 1000);
    }

    @Test
    void withNoFollowersOnlyTheAuthorsFeedIsWritten() {
        when(followers.findFollowerIds(eq(author), isNull(), anyInt())).thenReturn(List.of());

        service.fanOut(event);

        verify(feeds).addAndTrim(List.of(author), postId, CREATED.toEpochMilli(), 800);
        verify(feeds).addAndTrim(List.of(), postId, CREATED.toEpochMilli(), 800);
        verify(followers, times(1)).findFollowerIds(any(), any(), anyInt());
    }

    @Test
    void aShortPageEndsThePaging() {
        List<UUID> page = ids(3);
        when(followers.findFollowerIds(author, null, 1000)).thenReturn(page);

        service.fanOut(event);

        verify(feeds).addAndTrim(page, postId, CREATED.toEpochMilli(), 800);
        verify(followers, times(1)).findFollowerIds(any(), any(), anyInt());
    }

    @Test
    void aFullPageTriggersOneMoreCallWithTheLastIdAndEveryPageIsStored() {
        List<UUID> first = ids(1000);
        List<UUID> second = ids(1000);
        when(followers.findFollowerIds(author, null, 1000)).thenReturn(first);
        when(followers.findFollowerIds(author, first.get(999), 1000)).thenReturn(second);
        when(followers.findFollowerIds(author, second.get(999), 1000)).thenReturn(List.of());

        service.fanOut(event);

        InOrder order = inOrder(followers, feeds);
        order.verify(followers).findFollowerIds(author, null, 1000);
        order.verify(feeds).addAndTrim(first, postId, CREATED.toEpochMilli(), 800);
        order.verify(followers).findFollowerIds(author, first.get(999), 1000);
        order.verify(feeds).addAndTrim(second, postId, CREATED.toEpochMilli(), 800);
        order.verify(followers).findFollowerIds(author, second.get(999), 1000);
    }

    @Test
    void theConfiguredMaxSizeIsPassedToTheStore() {
        FanoutServiceImpl small = new FanoutServiceImpl(followers, feeds,
                new FanoutProperties("fanout", 3, 50, Duration.ofSeconds(1)));
        List<UUID> page = ids(2);
        when(followers.findFollowerIds(author, null, 1000)).thenReturn(page);

        small.fanOut(event);

        verify(feeds).addAndTrim(List.of(author), postId, CREATED.toEpochMilli(), 50);
        verify(feeds).addAndTrim(page, postId, CREATED.toEpochMilli(), 50);
    }

    @Test
    void processingTheSameEventTwiceRepeatsTheSameStoreCalls() {
        List<UUID> page = ids(2);
        when(followers.findFollowerIds(author, null, 1000)).thenReturn(page);

        service.fanOut(event);
        service.fanOut(event);

        verify(feeds, times(2)).addAndTrim(List.of(author), postId, CREATED.toEpochMilli(), 800);
        verify(feeds, times(2)).addAndTrim(page, postId, CREATED.toEpochMilli(), 800);
        verifyNoMoreInteractions(feeds);
    }
}
