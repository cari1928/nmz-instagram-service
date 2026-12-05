# ticket-4-1 POST post

**Epic:** E4 Posts · **Depends on:** [ticket-3-1](../epic3/ticket-3-1.md) (media upload), [ticket-1-2](../epic1/ticket-1-2.md) (user profile cache), ticket-0-3 (`posts` and `outbox_events` tables) · **Next:** ticket-4-2 Outbox relay

## Goal
An authenticated user can create a post from a `READY` media item and read a post by id. Creating a post writes the post and its outbox event in one transaction. Publishing the event to Kafka is the next ticket.

## Scope
### Endpoints
As in [endpoints.md](../../endpoints.md#phase-2-create-post) and the [Phase 2 sequence diagram](../../design.md#phase-2-a-creates-the-post).

| Method | Path | Success | Errors (problem+json) |
|--------|------|---------|-----------------------|
| POST | `/v1/posts` | `201` `{ postId, status, createdAt }` (`200` when the idempotency key was already used) | `400` validation or missing/invalid `Idempotency-Key`, `401`, `404` media not found or not yours, `409` media not `READY`, already used by a post, or key reused with a different media |
| GET | `/v1/posts/{postId}` | `200` post with author and media URLs | `400` malformed id, `401`, `404` unknown or deleted post |

### Create post
- Request: `{ mediaId, caption }`. `caption` is optional, max 2200 characters. Header `Idempotency-Key` (a UUID) is **required**.
- Media checks through the `media` module: it exists and belongs to the caller (otherwise `404`, do not reveal other users' media), is `READY` (otherwise `409`), and is not already attached to a post (`409`).
- Small version: the media is already `READY`, so the post is saved as **`PUBLISHED`** straight away (large-scale plan: `PROCESSING` until the async media worker finishes).
- In **one transaction** (local Postgres, no distributed transaction):
  1. insert the post (random UUID, `author_id` = caller, `idempotency_key`, `created_at` from the app `Clock`);
  2. insert an `outbox_events` row: `type = PostPublished`, `aggregate_id` = post id, `published = false`, payload `{ "postId", "authorId", "createdAt" }` (the event in [endpoints.md](../../endpoints.md#phase-3-fan-out-internal)).
- **Idempotency** (scope: per author): the same key again returns the original post with `200` and creates nothing new (no second post, no second outbox row). The same key with a different `mediaId` → `409`. The unique constraints `(author_id, idempotency_key)` and `media_id` are the source of truth: on a violation from a race, re-read and answer as above.

### Read post (`GET /v1/posts/{postId}`)
- Any authenticated user can read any `PUBLISHED` post (no private accounts). A non-`PUBLISHED` post is visible only to its author; `DELETED` and unknown posts return `404`.
- Response as in [endpoints.md](../../endpoints.md#phase-2-create-post): `postId`, `author { id, username, avatarUrl }`, `media`, `caption`, `status`, `createdAt`. In the small version `media` has a single `1080` entry and `avatarUrl` is `null`.
- Media URLs are built from the rendition keys with the media URL builder from ticket-3-1.

### Cache-aside (Redis `post:{postId}`)
- HASH with `authorId`, `caption`, `status`, `createdAt` and the rendition keys (JSON string), TTL **10 minutes**. Keys, not URLs, are cached so a change to the public base URL needs no flush.
- Read: cache → on miss, Postgres → fill. The post is created without pre-filling the cache.
- Redis errors are logged and swallowed (a failure looks like a miss), the same way as `UserProfileCache` in ticket-1-2.
- `PostCache` (get / put / evict) is a public helper inside `posts`; the feed ticket reuses it for hydration.

### Needed from other modules
- `media` (ticket-3-1): look up a media item by id with owner, status and rendition keys, and turn a key into a public URL. Use what ticket-3-1 exposes; if a method is missing, add it there (read-only, no new behavior).
- `users`: a small `AuthorSummary` (`id`, `username`, `avatarUrl`) and `findAuthor(id)` / `findAuthors(ids)` (batch, used by the feed later) built on `UserProfileCache` with a Postgres fallback.

### Module layout (in `posts`)
```
posts/
  controller/PostController
  service/PostService, impl/PostServiceImpl
  service/helpers/PostCache, OutboxEventFactory
  dao/entity/Post, OutboxEvent
  dao/repository/PostRepository, OutboxEventRepository
  dto/CreatePostRequest, CreatePostResponse, PostResponse
```
- The caller is `@AuthenticationPrincipal AuthenticatedUser` (ticket-1-1).
- The outbox `payload` column is `jsonb`; map it as a JSON column.

## Out of scope
- Publishing outbox events to Kafka (ticket-4-2).
- Listing a user's posts (ticket-4-3).
- Editing or deleting posts, multiple images per post, hashtags, mentions.
- Fan-out and feeds (E5, E6).
- Integration tests (ticket-4-4).

## Tasks
1. `Post` and `OutboxEvent` entities and repositories (tables exist from ticket-0-3).
2. `AuthorSummary` and `findAuthor(s)` in `users`; media lookup contract confirmed with ticket-3-1.
3. `PostCache` and `OutboxEventFactory`.
4. `PostServiceImpl.create` (checks, one transaction, idempotency) and `get`; `PostController` and DTOs.
5. `endpoints.md` already notes that the small version returns `status: PUBLISHED` (done when this ticket was written); keep it in sync if the response changes.
6. Unit tests (below).

## Unit tests (module only, no Spring context, no infra)
- Create: missing/invalid idempotency key, caption over 2200, missing `mediaId` → bad request; media not found or not owned → not found; media not `READY` → conflict; media already used → conflict.
- Create success: saves a `PUBLISHED` post for the caller and an outbox event with `PostPublished`, the post id as `aggregate_id`, `published = false` and the expected payload; both saves happen in the same transactional method.
- Idempotency: same key and same media returns the existing post flagged as a replay (`200`), with no new post or outbox event; same key and different media → conflict; a unique-constraint violation from a race resolves to the existing post.
- Get: cache hit skips the repository; miss reads the repository and fills the cache; unknown or `DELETED` → not found; non-author reading a non-`PUBLISHED` post → not found, author reading it → found; media URLs built from the cached keys.
- Cache failure (the cache helper throws) → the post is still returned from the repository.

## Acceptance criteria
Checked by hand with curl (docker compose + `app`), logged in as `ann`, with a `READY` media item created through the ticket-3-1 flow:
- `POST /v1/posts` with an `Idempotency-Key` returns `201` with `status: PUBLISHED`; the row exists in `posts` and one row in `outbox_events` (`PostPublished`, `published = false`, payload with `postId`, `authorId`, `createdAt`).
- Repeating the identical request returns `200` with the same `postId`; still one post and one outbox row.
- Same key with another media → `409`; same media with a new key → `409`.
- Media of another user (`bob`'s) → `404`; media still `UPLOADING` → `409`.
- Missing or invalid `Idempotency-Key`, and a 2201-character caption → `400`; no token → `401`; all problem+json.
- `GET /v1/posts/{postId}` as `bob` → `200` with author `ann`, `avatarUrl: null`, and a media URL that downloads the 1080 px rendition; the key `post:{postId}` appears in Redis with a TTL of at most 600 s after the first read.
- With Redis stopped, the `GET` still returns `200`.
- Unknown id → `404`; malformed id → `400`.
- Unit tests pass with `mvn test`.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- Unit tests in the module; the integration tests come in ticket-4-4.

## Things to be aware of
- **Outbox rows pile up until ticket-4-2:** nothing publishes them yet, so `published` stays `false`. That is expected at this point.
- **Small version differs from the sequence diagram's large-scale note:** the post is `PUBLISHED` on creation; the `PROCESSING` state exists in the schema but is only used by the future async media worker.
- **Idempotency is scoped to the author:** two users can reuse the same key. Keys are never expired in the small version.
- **Caption is stored as plain text, as received:** no sanitizing on the backend; the FE must render it as text, not HTML.
- **Module order:** `posts` depends on `users` and `media`, matching the dependency chain in [design.md](../../design.md#repo-structure-small-version). Nothing in `users` or `media` may depend back on `posts`.
- **Unconfirmed names:** the media lookup and URL builder names come from ticket-3-1; the media classes were not visible in the source tree when this ticket was written, so check the real signatures before coding.

## Deviations
- **Cache failure test lives on `PostCache`:** `PostCache` already swallows Redis errors (as `UserProfileCache` does), so the "Redis fails, post still returned" unit test is `PostCacheTest`. `PostServiceImpl` has no try/catch of its own around the cache.
- **Outbox `payload` is a `Map<String, Object>` JSON column:** mapped with `@JdbcTypeCode(SqlTypes.JSON)`, the same approach as `Media.renditions`, instead of a raw JSON string.
- **`posts` placeholder `package-info.java` files removed:** the packages now contain classes.
- **Not run by hand yet:** the curl acceptance checks and the "Redis stopped" case are not done. A throwaway integration test (since deleted) covered create, replay, conflicts, 400/401, `GET`, the Redis key and its TTL.
