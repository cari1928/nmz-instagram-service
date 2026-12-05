package com.instagram.feed.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.instagram.common.exception.BadRequestException;
import com.instagram.common.exception.ServiceUnavailableException;
import com.instagram.common.utilities.PageCursor;
import com.instagram.feed.dto.FeedResponse;
import com.instagram.feed.service.helpers.FeedEntry;
import com.instagram.feed.service.helpers.FeedProperties;
import com.instagram.feed.service.helpers.FeedReader;
import com.instagram.media.service.helpers.MediaUrlBuilder;
import com.instagram.posts.dao.entity.PostStatus;
import com.instagram.posts.dto.CachedPost;
import com.instagram.posts.service.PostService;
import com.instagram.users.dto.AuthorSummary;
import com.instagram.users.service.FollowingLookup;
import com.instagram.users.service.UserService;

class FeedServiceImplTest {

    private final FeedReader reader = mock(FeedReader.class);
    private final PostService posts = mock(PostService.class);
    private final UserService users = mock(UserService.class);
    private final FollowingLookup following = mock(FollowingLookup.class);
    private final UUID me = UUID.randomUUID();
    private final UUID ann = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private final Map<UUID, CachedPost> db = new HashMap<>();
    private FeedServiceImpl service;

    @BeforeEach
    void setUp() {
        service = service(200);
        when(posts.findByIds(anyCollection())).thenAnswer(inv -> {
            Map<UUID, CachedPost> found = new HashMap<>();
            for (UUID id : inv.<Collection<UUID>>getArgument(0)) {
                if (db.containsKey(id)) {
                    found.put(id, db.get(id));
                }
            }
            return found;
        });
        when(following.findFollowedAmong(any(), anyCollection())).thenReturn(Set.of(ann));
        when(users.findAuthors(anyCollection())).thenAnswer(inv -> {
            Map<UUID, AuthorSummary> authors = new HashMap<>();
            for (UUID id : inv.<Collection<UUID>>getArgument(0)) {
                authors.put(id, new AuthorSummary(id, "u-" + id.toString().substring(0, 4), null));
            }
            return authors;
        });
    }

    private FeedServiceImpl service(int maxScan) {
        return new FeedServiceImpl(reader, posts, users, following,
                new MediaUrlBuilder("http://localhost:4566/media"), new FeedProperties(maxScan));
    }

    /** A post in the fake database and its feed entry; ids are fixed-width so their string order is known. */
    private FeedEntry entry(String idPrefix, long score, UUID author, PostStatus status) {
        UUID id = UUID.fromString(idPrefix + "0000-0000-4000-8000-000000000000");
        db.put(id, new CachedPost(author, "c", status, Instant.ofEpochMilli(score), Map.of("1080", "renditions/x_1080.jpg")));
        return new FeedEntry(id.toString(), score);
    }

    private FeedEntry published(String idPrefix, long score, UUID author) {
        return entry(idPrefix, score, author, PostStatus.PUBLISHED);
    }

    // ---- limits and cursor

    @Test
    void limitDefaultsTo20AndIsCappedAt50() {
        when(reader.read(any(), any(), anyInt(), anyInt())).thenReturn(List.of());

        service.getFeed(me, null, null);
        service.getFeed(me, null, 500);

        verify(reader).read(me, null, 0, 21);
        verify(reader).read(me, null, 0, 51);
    }

    @Test
    void nonPositiveLimitsAndInvalidCursorsAreRejected() {
        assertThatThrownBy(() -> service.getFeed(me, null, 0)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getFeed(me, null, -1)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getFeed(me, "garbage", 10)).isInstanceOf(BadRequestException.class);
        verifyNoInteractions(reader);
    }

    @Test
    void anEmptyFeedGivesAnEmptyPageAndNoCursor() {
        when(reader.read(me, null, 0, 21)).thenReturn(List.of());

        FeedResponse page = service.getFeed(me, null, null);

        assertThat(page.items()).isEmpty();
        assertThat(page.nextCursor()).isNull();
        verifyNoInteractions(users);
    }

    // ---- filtering

    @Test
    void keepsFollowedAndOwnPostsAndDropsEverythingElse() {
        FeedEntry fromAnn = published("a1", 900, ann);
        FeedEntry fromBob = published("b1", 800, bob);
        FeedEntry mine = published("c1", 700, me);
        FeedEntry deleted = entry("d1", 600, ann, PostStatus.DELETED);
        FeedEntry processing = entry("e1", 500, ann, PostStatus.PROCESSING);
        FeedEntry missing = new FeedEntry(UUID.randomUUID().toString(), 400);
        when(reader.read(me, null, 0, 21)).thenReturn(List.of(fromAnn, fromBob, mine, deleted, processing, missing));

        FeedResponse page = service.getFeed(me, null, null);

        assertThat(page.items()).extracting(i -> i.postId().toString())
                .containsExactly(fromAnn.postId(), mine.postId());
        assertThat(page.nextCursor()).isNull();
        verify(reader).remove(me, List.of(deleted.postId(), missing.postId()));
    }

    // ---- chunk loop and cursor

    @Test
    void filteredEntriesTriggerAnotherChunkUntilThePageIsFull() {
        List<FeedEntry> firstChunk = List.of(published("b1", 900, bob), published("b2", 890, bob),
                published("b3", 880, bob));
        FeedEntry keep1 = published("a1", 870, ann);
        FeedEntry keep2 = published("a2", 860, ann);
        List<FeedEntry> secondChunk = List.of(keep1, keep2, published("b4", 850, bob));
        when(reader.read(me, null, 0, 3)).thenReturn(firstChunk);
        when(reader.read(me, null, 3, 3)).thenReturn(secondChunk);

        FeedResponse page = service.getFeed(me, null, 2);

        assertThat(page.items()).extracting(i -> i.postId().toString()).containsExactly(keep1.postId(), keep2.postId());
        verify(reader, times(2)).read(eq(me), isNull(), anyInt(), eq(3));
        // the page filled on keep2, so the cursor is the last examined entry and there may be more
        assertThat(PageCursor.decode(page.nextCursor())).isEqualTo(new PageCursor(860, UUID.fromString(keep2.postId())));
    }

    @Test
    void theCursorIsTheLastExaminedEntryNotTheLastReturnedItem() {
        FeedEntry kept = published("a1", 900, ann);
        FeedEntry hidden = published("b1", 800, bob);
        FeedEntry extra = published("a2", 700, ann);
        when(reader.read(me, null, 0, 3)).thenReturn(List.of(kept, hidden, extra));

        FeedResponse page = service.getFeed(me, null, 2);

        assertThat(page.items()).hasSize(2);
        assertThat(PageCursor.decode(page.nextCursor())).isEqualTo(new PageCursor(700, UUID.fromString(extra.postId())));
    }

    @Test
    void theScanLimitEndsTheRequestWithAShortPageAndACursor() {
        FeedServiceImpl limited = service(3);
        List<FeedEntry> chunk = List.of(published("b1", 900, bob), published("b2", 890, bob),
                published("b3", 880, bob), published("b4", 870, bob), published("a1", 860, ann));
        when(reader.read(me, null, 0, 6)).thenReturn(chunk);

        FeedResponse page = limited.getFeed(me, null, 5);

        assertThat(page.items()).isEmpty();
        assertThat(PageCursor.decode(page.nextCursor()).epochMs()).isEqualTo(880);
    }

    @Test
    void theEndOfTheListGivesANullCursor() {
        FeedEntry only = published("a1", 900, ann);
        when(reader.read(me, null, 0, 3)).thenReturn(List.of(only));

        assertThat(service.getFeed(me, null, 2).nextCursor()).isNull();
    }

    // ---- ties

    @Test
    void entriesWithTheCursorsScoreAreSkippedOrKeptByPostId() {
        // order inside one score is descending by id: c3, c2 (the cursor), c1
        FeedEntry c3 = published("c3", 500, ann);
        FeedEntry c2 = published("c2", 500, ann);
        FeedEntry c1 = published("c1", 500, ann);
        FeedEntry older = published("d1", 400, ann);
        PageCursor cursor = new PageCursor(500, UUID.fromString(c2.postId()));
        when(reader.read(me, cursor, 0, 11)).thenReturn(List.of(c3, c2, c1, older));

        FeedResponse page = service.getFeed(me, cursor.encode(), 10);

        assertThat(page.items()).extracting(i -> i.postId().toString()).containsExactly(c1.postId(), older.postId());
    }

    // ---- hydration

    @Test
    void hydrationIsBatchedAndItemsHaveTheListShape() {
        FeedEntry one = published("a1", 900, ann);
        FeedEntry two = published("a2", 800, me);
        when(reader.read(me, null, 0, 21)).thenReturn(List.of(one, two));

        FeedResponse page = service.getFeed(me, null, null);

        verify(following, times(1)).findFollowedAmong(eq(me), anyCollection());
        verify(posts, times(1)).findByIds(anyCollection());
        verify(users, times(1)).findAuthors(anyCollection());
        assertThat(page.items().get(0).media())
                .containsEntry("1080", "http://localhost:4566/media/renditions/x_1080.jpg");
        assertThat(page.items().get(0).author().id()).isEqualTo(ann);
        assertThat(page.items().get(0).caption()).isEqualTo("c");
        assertThat(page.items().get(0).createdAt()).isEqualTo(Instant.ofEpochMilli(900));
        verify(reader, never()).remove(any(), any());
    }

    // ---- failures

    @Test
    void aRedisFailureOnTheFeedReadIsServiceUnavailable() {
        when(reader.read(any(), any(), anyInt(), anyInt()))
                .thenThrow(new ServiceUnavailableException("down", new IllegalStateException()));

        assertThatThrownBy(() -> service.getFeed(me, null, null)).isInstanceOf(ServiceUnavailableException.class);
    }
}
