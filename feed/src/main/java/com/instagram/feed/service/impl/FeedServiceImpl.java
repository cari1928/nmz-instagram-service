package com.instagram.feed.service.impl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

import com.instagram.common.exception.BadRequestException;
import com.instagram.common.utilities.PageCursor;
import com.instagram.feed.dto.FeedResponse;
import com.instagram.feed.service.FeedService;
import com.instagram.feed.service.helpers.FeedEntry;
import com.instagram.feed.service.helpers.FeedProperties;
import com.instagram.feed.service.helpers.FeedReader;
import com.instagram.media.service.helpers.MediaUrlBuilder;
import com.instagram.posts.dao.entity.PostStatus;
import com.instagram.posts.dto.CachedPost;
import com.instagram.posts.dto.PostListItem;
import com.instagram.posts.service.PostService;
import com.instagram.users.dto.AuthorSummary;
import com.instagram.users.service.FollowingLookup;
import com.instagram.users.service.UserService;

@Service
@EnableConfigurationProperties(FeedProperties.class)
public class FeedServiceImpl implements FeedService {

    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 50;

    private final FeedReader reader;
    private final PostService posts;
    private final UserService users;
    private final FollowingLookup following;
    private final MediaUrlBuilder urls;
    private final FeedProperties properties;

    public FeedServiceImpl(FeedReader reader, PostService posts, UserService users, FollowingLookup following,
            MediaUrlBuilder urls, FeedProperties properties) {
        this.reader = reader;
        this.posts = posts;
        this.users = users;
        this.following = following;
        this.urls = urls;
        this.properties = properties;
    }

    @Override
    public FeedResponse getFeed(UUID callerId, String cursor, Integer limit) {
        int pageSize = limit == null ? DEFAULT_LIMIT : Math.min(limit, MAX_LIMIT);
        if (pageSize < 1) {
            throw new BadRequestException("limit must be at least 1");
        }
        PageCursor after = cursor == null || cursor.isEmpty() ? null : PageCursor.decode(cursor);

        List<Kept> kept = new ArrayList<>();
        List<String> stale = new ArrayList<>();
        FeedEntry lastExamined = null;
        boolean exhausted = false;
        boolean stoppedEarly = false;
        int scanned = 0;
        int offset = 0;
        while (kept.size() < pageSize && scanned < properties.maxScan() && !exhausted) {
            List<FeedEntry> chunk = reader.read(callerId, after, offset, pageSize + 1);
            offset += chunk.size();
            exhausted = chunk.size() < pageSize + 1;
            List<FeedEntry> candidates = chunk.stream().filter(e -> !alreadyReturned(e, after)).toList();
            Map<UUID, CachedPost> found = posts.findByIds(parseIds(candidates));
            Set<UUID> followed = following.findFollowedAmong(callerId, authorsOf(found));

            for (int i = 0; i < candidates.size(); i++) {
                if (kept.size() == pageSize || scanned == properties.maxScan()) {
                    stoppedEarly = true;
                    break;
                }
                FeedEntry entry = candidates.get(i);
                scanned++;
                lastExamined = entry;
                UUID postId = parseId(entry.postId());
                CachedPost post = postId == null ? null : found.get(postId);
                if (post == null || post.status() == PostStatus.DELETED) {
                    stale.add(entry.postId());
                } else if (post.status() == PostStatus.PUBLISHED
                        && (post.authorId().equals(callerId) || followed.contains(post.authorId()))) {
                    kept.add(new Kept(postId, post));
                }
            }
            if (stoppedEarly) {
                break;
            }
        }
        if (!stale.isEmpty()) {
            reader.remove(callerId, stale);
        }

        boolean more = stoppedEarly || !exhausted;
        String nextCursor = more && lastExamined != null ? cursorOf(lastExamined) : null;
        return new FeedResponse(hydrate(kept), nextCursor);
    }

    private List<PostListItem> hydrate(List<Kept> kept) {
        if (kept.isEmpty()) {
            return List.of();
        }
        Set<UUID> authorIds = new LinkedHashSet<>();
        kept.forEach(k -> authorIds.add(k.post().authorId()));
        Map<UUID, AuthorSummary> authors = users.findAuthors(authorIds);
        return kept.stream().map(k -> {
            Map<String, String> media = new HashMap<>();
            k.post().renditions().forEach((width, key) -> media.put(width, urls.url(key)));
            return new PostListItem(k.postId(), authors.get(k.post().authorId()), media, k.post().caption(),
                    k.post().createdAt());
        }).toList();
    }

    private record Kept(UUID postId, CachedPost post) {
    }

    private static boolean alreadyReturned(FeedEntry entry, PageCursor after) {
        // same score as the cursor and a post id at or after it: returned by an earlier page (ties sort by id, descending)
        return after != null && entry.score() == after.epochMs() && entry.postId().compareTo(after.id().toString()) >= 0;
    }

    private static List<UUID> parseIds(List<FeedEntry> entries) {
        return entries.stream().map(e -> parseId(e.postId())).filter(id -> id != null).toList();
    }

    private static Set<UUID> authorsOf(Map<UUID, CachedPost> found) {
        Set<UUID> authors = new LinkedHashSet<>();
        found.values().forEach(p -> authors.add(p.authorId()));
        return authors;
    }

    private static UUID parseId(String postId) {
        try {
            return UUID.fromString(postId);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String cursorOf(FeedEntry entry) {
        return new PageCursor(entry.score(), UUID.fromString(entry.postId())).encode();
    }
}
