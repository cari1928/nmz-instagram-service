package com.instagram.posts.service.impl;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.instagram.common.exception.BadRequestException;
import com.instagram.common.exception.ConflictException;
import com.instagram.common.exception.ForbiddenException;
import com.instagram.common.exception.NotFoundException;
import com.instagram.common.utilities.PageCursor;
import com.instagram.media.dao.entity.MediaStatus;
import com.instagram.media.dto.MediaInfo;
import com.instagram.media.service.MediaService;
import com.instagram.media.service.helpers.MediaUrlBuilder;
import com.instagram.posts.dao.entity.OutboxEvent;
import com.instagram.posts.dao.entity.Post;
import com.instagram.posts.dao.entity.PostStatus;
import com.instagram.posts.dao.repository.OutboxEventRepository;
import com.instagram.posts.dao.repository.PostQueryRepository;
import com.instagram.posts.dao.repository.PostRepository;
import com.instagram.posts.dao.repository.PostWriteRepository;
import com.instagram.posts.dto.CachedPost;
import com.instagram.posts.dto.CreatePostRequest;
import com.instagram.posts.dto.CreatePostResponse;
import com.instagram.posts.dto.CreatePostResult;
import com.instagram.posts.dto.PostListItem;
import com.instagram.posts.dto.PostListResponse;
import com.instagram.posts.dto.PostResponse;
import com.instagram.posts.dto.PostRow;
import com.instagram.posts.dto.UpdatePostRequest;
import com.instagram.posts.service.PostService;
import com.instagram.posts.service.helpers.OutboxEventFactory;
import com.instagram.posts.service.helpers.PostCache;
import com.instagram.users.dto.AuthorSummary;
import com.instagram.users.service.UserService;

@Service
public class PostServiceImpl implements PostService {

    static final int MAX_CAPTION = 2200;
    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 50;

    private final PostRepository posts;
    private final PostQueryRepository postQueries;
    private final PostWriteRepository writes;
    private final OutboxEventRepository outbox;
    private final OutboxEventFactory events;
    private final PostCache cache;
    private final MediaService media;
    private final MediaUrlBuilder urls;
    private final UserService users;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PostServiceImpl(PostRepository posts, PostQueryRepository postQueries, PostWriteRepository writes,
            OutboxEventRepository outbox, OutboxEventFactory events,
            PostCache cache, MediaService media, MediaUrlBuilder urls, UserService users, TransactionTemplate tx,
            Clock clock) {
        this.posts = posts;
        this.postQueries = postQueries;
        this.writes = writes;
        this.outbox = outbox;
        this.events = events;
        this.cache = cache;
        this.media = media;
        this.urls = urls;
        this.users = users;
        this.tx = tx;
        this.clock = clock;
    }

    // Not @Transactional as a whole: a unique-constraint race aborts the transaction in Postgres, so the
    // re-read after it must run outside. Only the two inserts share a transaction (see tx below).
    @Override
    public CreatePostResult create(UUID callerId, String idempotencyKey, CreatePostRequest request) {
        UUID key = parseKey(idempotencyKey);
        if (request == null || request.mediaId() == null) {
            throw new BadRequestException("mediaId is required");
        }
        if (request.caption() != null && request.caption().length() > MAX_CAPTION) {
            throw new BadRequestException("caption must be at most " + MAX_CAPTION + " characters");
        }
        Post existing = posts.findByAuthorIdAndIdempotencyKey(callerId, key).orElse(null);
        if (existing != null) {
            return replay(existing, request);
        }
        checkMedia(callerId, request.mediaId());

        Post post = new Post(UUID.randomUUID(), callerId, request.mediaId(), request.caption(), PostStatus.PUBLISHED,
                key, clock.instant().truncatedTo(ChronoUnit.MILLIS));
        OutboxEvent event = events.postPublished(post);
        try {
            tx.executeWithoutResult(status -> {
                posts.saveAndFlush(post);
                outbox.save(event);
            });
        } catch (DataIntegrityViolationException e) {
            Post winner = posts.findByAuthorIdAndIdempotencyKey(callerId, key)
                    .orElseThrow(() -> new ConflictException("Media is already used by a post"));
            return replay(winner, request);
        }
        return new CreatePostResult(toCreateResponse(post), false);
    }

    @Override
    public PostResponse get(UUID viewerId, UUID postId) {
        CachedPost post = cache.get(postId).orElseGet(() -> loadAndCache(postId));
        boolean visible = post.status() == PostStatus.PUBLISHED
                || (post.status() != PostStatus.DELETED && post.authorId().equals(viewerId));
        if (!visible) {
            throw new NotFoundException("Post " + postId + " does not exist");
        }
        Map<String, String> mediaUrls = new HashMap<>();
        post.renditions().forEach((width, key) -> mediaUrls.put(width, urls.url(key)));
        return new PostResponse(postId, users.findAuthor(post.authorId()), mediaUrls, post.caption(), post.status(),
                post.createdAt());
    }

    @Override
    public PostListResponse listByAuthor(UUID userId, String cursor, Integer limit) {
        int pageSize = limit == null ? DEFAULT_LIMIT : Math.min(limit, MAX_LIMIT);
        if (pageSize < 1) {
            throw new BadRequestException("limit must be at least 1");
        }
        PageCursor after = cursor == null || cursor.isEmpty() ? null : PageCursor.decode(cursor);
        AuthorSummary author = users.findAuthor(userId);

        List<PostRow> rows = postQueries.findPublishedByAuthor(userId, after, pageSize + 1);
        boolean hasNext = rows.size() > pageSize;
        List<PostRow> page = hasNext ? rows.subList(0, pageSize) : rows;
        Map<UUID, MediaInfo> mediaById = page.isEmpty() ? Map.of()
                : media.findAll(page.stream().map(PostRow::mediaId).toList());
        List<PostListItem> items = page.stream().map(row -> new PostListItem(row.id(), author,
                mediaUrls(mediaById.get(row.mediaId())), row.caption(), row.createdAt())).toList();
        String nextCursor = hasNext
                ? new PageCursor(page.get(page.size() - 1).createdAt().toEpochMilli(), page.get(page.size() - 1).id())
                        .encode()
                : null;
        return new PostListResponse(items, nextCursor);
    }

    @Override
    public Map<UUID, CachedPost> findByIds(Collection<UUID> postIds) {
        Map<UUID, CachedPost> found = new HashMap<>();
        List<UUID> misses = new ArrayList<>();
        for (UUID id : postIds) {
            cache.get(id).ifPresentOrElse(cached -> found.put(id, cached), () -> misses.add(id));
        }
        if (misses.isEmpty()) {
            return found;
        }
        List<Post> loaded = posts.findAllById(misses);
        Map<UUID, MediaInfo> mediaById = loaded.isEmpty() ? Map.of()
                : media.findAll(loaded.stream().map(Post::getMediaId).toList());
        for (Post post : loaded) {
            MediaInfo info = mediaById.get(post.getMediaId());
            Map<String, String> renditions = info == null || info.renditions() == null ? Map.of() : info.renditions();
            CachedPost cached = new CachedPost(post.getAuthorId(), post.getCaption(), post.getStatus(),
                    post.getCreatedAt(), renditions);
            cache.put(post.getId(), cached);
            found.put(post.getId(), cached);
        }
        return found;
    }

    // Not @Transactional: the single UPDATE commits on its own, so the eviction below always runs after the commit.
    @Override
    public void updateCaption(UUID callerId, UUID postId, UpdatePostRequest request) {
        if (request == null || request.caption() == null) {
            throw new BadRequestException("caption cannot be null");
        }
        if (request.caption().length() > MAX_CAPTION) {
            throw new BadRequestException("caption must be at most " + MAX_CAPTION + " characters");
        }
        Post post = posts.findById(postId).filter(p -> p.getStatus() != PostStatus.DELETED)
                .orElseThrow(() -> new NotFoundException("Post " + postId + " does not exist"));
        if (!post.getAuthorId().equals(callerId)) {
            if (post.getStatus() != PostStatus.PUBLISHED) {
                throw new NotFoundException("Post " + postId + " does not exist");
            }
            throw new ForbiddenException("Only the author can edit post " + postId);
        }
        if (writes.updateCaption(postId, callerId, request.caption()) == 0) {
            throw new NotFoundException("Post " + postId + " does not exist");
        }
        cache.evict(postId);
    }

    private UUID parseKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BadRequestException("Idempotency-Key header is required");
        }
        try {
            return UUID.fromString(idempotencyKey.trim());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Idempotency-Key must be a UUID");
        }
    }

    private CreatePostResult replay(Post existing, CreatePostRequest request) {
        if (!existing.getMediaId().equals(request.mediaId())) {
            throw new ConflictException("Idempotency-Key was already used with a different media");
        }
        return new CreatePostResult(toCreateResponse(existing), true);
    }

    private void checkMedia(UUID callerId, UUID mediaId) {
        MediaInfo info = media.find(mediaId).filter(m -> m.ownerId().equals(callerId))
                .orElseThrow(() -> new NotFoundException("Media " + mediaId + " does not exist"));
        if (info.status() != MediaStatus.READY) {
            throw new ConflictException("Media is not READY");
        }
        if (posts.existsByMediaId(mediaId)) {
            throw new ConflictException("Media is already used by a post");
        }
    }

    private CachedPost loadAndCache(UUID postId) {
        Post post = posts.findById(postId)
                .orElseThrow(() -> new NotFoundException("Post " + postId + " does not exist"));
        Map<String, String> renditions = media.find(post.getMediaId()).map(MediaInfo::renditions).orElse(Map.of());
        CachedPost cached = new CachedPost(post.getAuthorId(), post.getCaption(), post.getStatus(),
                post.getCreatedAt(), renditions == null ? Map.of() : renditions);
        cache.put(postId, cached);
        return cached;
    }

    private static CreatePostResponse toCreateResponse(Post post) {
        Instant createdAt = post.getCreatedAt();
        return new CreatePostResponse(post.getId(), post.getStatus(), createdAt);
    }

    private Map<String, String> mediaUrls(MediaInfo info) {
        Map<String, String> result = new HashMap<>();
        if (info != null && info.renditions() != null) {
            info.renditions().forEach((width, key) -> result.put(width, urls.url(key)));
        }
        return result;
    }
}
