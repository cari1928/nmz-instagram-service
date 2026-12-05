# Design

## Index
1. [Scope & phases](#scope--phases)
2. [Functional requirements](#functional-requirements)
3. [Non-functional requirements](#non-functional-requirements)
4. [Microservices](#microservices)
5. [Stack](#stack)
6. [Fan-out strategy (large-scale plan)](#fan-out-strategy-large-scale-plan)
7. [Build scope: small working version](#build-scope-small-working-version)
8. [Repo structure (small version)](#repo-structure-small-version)
9. [Seed data (dev)](#seed-data-dev)
10. [Sequence diagrams](#sequence-diagrams)
11. [Caching strategy](#caching-strategy)

Related: [endpoints.md](endpoints.md) · [data-model.md](data-model.md)

## Scope & phases
Scenario: B follows A. A posts a photo and it shows up in B's feed.

| # | Phase | Summary |
|---|-------|---------|
| 1 | A uploads the media | Client uploads bytes straight to S3 via pre-signed URL |
| 2 | A creates the post | Post row + outbox event written in one Postgres trx |
| 3 | Server fans out | Worker pushes `post_id` into each follower's Redis feed |
| 4 | B reads the feed | Feed Service reads Redis, hydrates, ranks, returns page |

## Functional requirements
- Upload an image (resumable, retry-safe).
- Create a post (media + caption) and see it immediately as the author.
- Followers see new posts in their feed.
- Feed is paginated (cursor), newest/ranked first.
- Users: register, log in, view own/other profiles, edit own profile.
- Follow / unfollow users; list followers and following.
- List a user's posts (`GET /v1/users/{id}/posts`): a profile and testing helper, not in the original requirements.
- Deleted posts and blocked users disappear from feeds (the feed filters `DELETED` posts; a delete-post endpoint is out of scope for the small version).

## Non-functional requirements
- **Latency:** feed read p99 < 200 ms; post visible to followers within ~5 s.
- **Availability:** 99.9%+; feed reads favored over write freshness (AP for feed).
- **Consistency:** strong for posts/follows (Postgres); eventual for feeds.
- **Scalability:** read-heavy (~100:1); handle users with millions of followers.
- **Durability:** media and posts never lost; feed cache is rebuildable.
- **Idempotency:** retries of upload, post creation and fan-out must not duplicate.
- **Security:** JWT auth, rate limiting, pre-signed URLs with short TTL.

## Microservices
| Service | Responsibility |
|---------|----------------|
| API Gateway | Auth (JWT), rate limiting, routing |
| User/Graph Service | Users, follow/unfollow, follower lists |
| Media Service | Upload sessions, pre-signed URLs, image renditions |
| Posts Service | Create/read posts, writes outbox events |
| Fan-out Service (workers) | Consumes `PostPublished`, writes to follower feeds |
| Feed Service | Reads feed from Redis, hydrates, ranks, filters |
| Notification Service | Push notifications (later) |

## Stack
- **BE:** Java 21 + Spring Boot 4
- **FE:** React + TypeScript; plain CSS, React state/context, `react-router` only (no UI library)
- **Messaging:** Kafka
- **Cache:** Redis (feed lists, hot post/profile data)
- **Storage:** S3 (media) behind a CDN. Small version: LocalStack (S3 only, docker compose and Testcontainers; MinIO's community images are no longer pullable), standard S3 SDK so real S3 is a config change. LocalStack Community does not enforce bucket policies, so public/private access is defined but not enforced locally
- **DB:** PostgreSQL (transactions: post + outbox, follows)
- **Data access:** Spring Data JPA by default; `JdbcClient` for the outbox relay (`FOR UPDATE SKIP LOCKED`), follower keyset paging for fan-out, and atomic counter updates. Both share one transaction manager.
- **Migrations:** Liquibase (changelogs per module, included by a master changelog in `app`), no `ddl-auto`.
- **Build:** Maven, multi-module, versions pinned from the Spring Boot 4 BOM.
- **IDs:** random UUID (v4).
- **Errors:** RFC 7807 `application/problem+json`, one shared exception handler in `common`.
- **Auth:** JWT access token only (1 h), no refresh token in the small version. Auth logic in `users`, JWT filter in `app`.

## Fan-out strategy (large-scale plan)
**Hybrid**: fan-out on write for normal accounts, fan-out on read for celebrities.
- **Push (normal accounts):** on `PostPublished`, workers page through the author's followers and `ZADD feed:{follower_id}` for each, capped at ~800 entries. The author's own feed (`feed:{author_id}`) gets the post too.
- **Pull (celebrity accounts, `users.is_celebrity = true`, e.g. followers > 100k):** fan-out is skipped. Feed Service reads `feed:{userId}`, fetches recent posts of the celebrities the user follows (cached in `recent_posts:{authorId}`), merges, then ranks.
- Reliability: transactional outbox → Kafka → fan-out consumers (at-least-once; `ZADD` is naturally idempotent).

## Build scope: small working version
The sections above describe the target design. The first build implements a subset. Everything omitted is still the plan, just deferred.

| Area | In the small version | Deferred (large-scale plan) |
|------|----------------------|-----------------------------|
| Fan-out | **Pure fan-out on write** for all accounts | Hybrid / celebrity pull path, `is_celebrity` logic, `recent_posts:*` cache |
| Services | Can be one Spring Boot app with modules per service (users, media, posts, feed, fan-out) | Separate deployable microservices, API Gateway |
| Kafka | Single topic `post-published`, 3 partitions, message key = `authorId` (per-author ordering), one consumer group, 3 retries then log and skip | Partitioning by follower shard, retries/DLQ |
| Ranking | Reverse-chronological | Ranking service (affinity, engagement) |
| Media | Original image + one rendition, generated **synchronously** in `POST /complete`, which sets `READY`. JPEG/PNG only, 10 MB max, one 1080 px-wide JPEG via `ImageIO`. Public-read bucket policy on renditions (LocalStack), no CDN | Async media worker (`PROCESSING` → `READY`), multiple renditions, moderation checks |
| Caching | Cache-aside for posts and profiles, feed in Redis | Tuned TTLs, cache warming, feed rebuild jobs |
| Avatars | None: `avatarUrl` is always `null`, no `avatarMediaId` on profile update (the `users.avatar_media_id` column exists but is unused) | Avatar upload via media; needs `users` to depend on `media` (module order inversion) |
| Notifications | None | Push via APNs/FCM |
| Scale | Single instance each of Postgres, Redis, Kafka (docker compose) | Sharded Postgres, Redis cluster, multi-broker Kafka |

Kept in the small version: all four phases, the transactional outbox, idempotency keys, cursor pagination, pre-signed S3 uploads.

## Repo structure (small version)
Maven multi-module, one module per planned microservice.

```
instagram-service/    (Maven root; the FE lives separately in instagram-ui/)
├── app/      only bootable module: main class, DB / Kafka / Redis / security config, master Liquibase changelog
├── common/   shared events, error types, base DTOs (no business logic)
├── users/    users, auth, follows (User/Graph Service)
├── media/
├── posts/    posts, outbox, outbox relay
├── fanout/   Kafka consumer, writes feeds
├── feed/     feed read, hydration
└── it/       ALL integration / end-to-end tests (depends on app; nothing depends on it)
```

Each feature module:
```
controller/        (fanout: listener/ instead)
service/           interfaces
  helpers/         mappers, small collaborators
  impl/
dao/
  entity/
  repository/
dto/
utilities/
```

Rules:
1. No dependency cycles: `common` ← `users` ← `media` ← `posts` ← `fanout`, `feed` ← `app`.
2. Cross-module calls only through service interfaces and DTOs, never another module's entities or repositories.
3. Modules reference each other by UUID, not JPA relations.
4. Each module owns its tables and its Liquibase changelog (`db/changelog/<module>/`). The master changelog in `app` includes them in dependency order (users → media → posts) so foreign keys resolve.
5. Feature modules are plain libraries; `app` component-scans them.
6. Optional: ArchUnit test to fail the build on boundary violations.

Testing:
- **Feature modules: unit tests only** (JUnit 5 + Mockito, no Spring context, no DB/Kafka/Redis). Repository and Kafka tests count as integration, so they live in `it`.
- **`it` module: all integration and end-to-end tests.** Boots the full `app` against real Postgres, Kafka, Redis and LocalStack (S3) via Testcontainers. Seed users are loaded with the Liquibase `dev` context.
- Integration tests are written in a dedicated IT ticket, the last ticket of each epic (see [epics.md](epics.md)); feature tickets ship with unit tests only.
- Small version keeps one shared `it` module. In the large-scale plan each microservice would own its own IT module.
- Maven: unit tests run with Surefire (`mvn test`); `it` runs with Failsafe (`mvn verify`).
- Core scenario test: A uploads → A posts → fan-out → B's `GET /v1/feed` contains the post.

## Seed data (dev)
Loaded by a Liquibase changeset with `context="dev"` in the `users` module. All users share one known dev password, `password123` (bcrypt hash generated once and committed in the changelog). Posts and media are **not** seeded; they are created through the API to exercise the real flow.

| User | Role |
|------|------|
| `ann` | A, the poster |
| `bob` | B, follows ann |
| `cara`, `dan` | extra followers of ann |
| `eve` | no follows, no followers (empty feed case) |
| `finn` | follows ann, nobody follows finn |

Follows: `bob→ann`, `cara→ann`, `dan→ann`, `finn→ann`, `ann→bob`, `bob→cara`. Counters are seeded to match. Details in [data-model.md](data-model.md#seed-data-dev).

## Sequence diagrams

### Phase 1: A uploads the media
```mermaid
sequenceDiagram
    participant A as A (React)
    participant GW as API Gateway
    participant M as Media Service
    participant S3
    participant DB as Postgres

    A->>GW: POST /v1/media/uploads
    GW->>M: forward (user = A)
    M->>DB: insert media (UPLOADING)
    M->>S3: create pre-signed URL
    M-->>A: uploadId, uploadUrl
    A->>S3: PUT image bytes
    A->>GW: POST /v1/media/uploads/{id}/complete
    GW->>M: forward
    M->>S3: fetch original, verify it exists
    M->>M: generate one rendition
    M->>S3: store rendition
    M->>DB: media status = READY
    M-->>A: mediaId, READY
```
Small version: `/complete` does the processing inline. Large-scale plan: `/complete` sets `PROCESSING` and returns; an async media worker generates the renditions (multiple sizes, moderation) and then sets `READY`.

### Phase 2: A creates the post
```mermaid
sequenceDiagram
    participant A as A (React)
    participant GW as API Gateway
    participant P as Posts Service
    participant DB as Postgres
    participant R as Outbox Relay
    participant K as Kafka

    A->>GW: POST /v1/posts (Idempotency-Key)
    GW->>P: forward (user = A)
    P->>DB: BEGIN
    P->>DB: insert post (PROCESSING)
    P->>DB: insert outbox_event (PostPublished)
    P->>DB: COMMIT
    P-->>A: 201 postId, PROCESSING
    R->>DB: poll unpublished events
    R->>K: publish PostPublished
    R->>DB: mark published
```
Small version: media is already `READY` when the post is created, so the post can be `PUBLISHED` in the same transaction as the outbox event. Large-scale plan: the post stays `PROCESSING` until the async media worker sets the media `READY`, then flips to `PUBLISHED` and emits the event.

### Phase 3: Server fans out to followers
```mermaid
sequenceDiagram
    participant K as Kafka
    participant F as Fan-out Worker
    participant G as User/Graph Service
    participant Redis

    K->>F: PostPublished (postId, authorId A)
    F->>Redis: ZADD feed:{A} (author sees own post)
    loop each page of A's followers
        F->>G: GET followers (cursor, limit)
        G-->>F: followerIds (includes B)
        F->>Redis: ZADD feed:{followerId} for each
        F->>Redis: ZREMRANGEBYRANK (trim to ~800)
    end
    F->>K: commit offset
```

### Phase 4: B reads the feed
```mermaid
sequenceDiagram
    participant B as B (React)
    participant GW as API Gateway
    participant FS as Feed Service
    participant Redis
    participant DB as Postgres
    participant CDN

    B->>GW: GET /v1/feed?limit=20
    GW->>FS: forward (user = B)
    FS->>Redis: ZREVRANGE feed:B
    Redis-->>FS: postIds
    FS->>Redis: MGET post:{id}, user:{id}
    opt cache miss
        FS->>DB: load posts, authors
        FS->>Redis: SET (cache-aside, TTL)
    end
    FS->>DB: one query: which of these authors does B follow?
    Note over FS: drop posts from unfollowed authors and DELETED posts
    FS-->>B: items, nextCursor
    B->>CDN: GET image URLs
    CDN-->>B: images
```

### Follow: POST /v1/users/{userId}/follow
```mermaid
sequenceDiagram
    participant B as B (React)
    participant GW as API Gateway
    participant U as Users Service
    participant DB as Postgres
    participant Redis

    B->>GW: POST /v1/users/{A}/follow
    GW->>U: forward (user = B)
    U->>DB: check A exists (404 if not, 400 if A = B)
    U->>DB: BEGIN
    U->>DB: INSERT follows (B, A) ON CONFLICT DO NOTHING
    alt row inserted
        U->>DB: A.follower_count + 1
        U->>DB: B.following_count + 1
    end
    U->>DB: COMMIT
    U->>Redis: DEL user:{A}, user:{B}
    U-->>B: 200 following = true
```
Idempotent: following twice returns `200` and does not double-count. After this, A's new posts fan out to `feed:B`. Older posts of A are not backfilled in the small version.

### Unfollow: DELETE /v1/users/{userId}/follow
```mermaid
sequenceDiagram
    participant B as B (React)
    participant GW as API Gateway
    participant U as Users Service
    participant DB as Postgres
    participant Redis

    B->>GW: DELETE /v1/users/{A}/follow
    GW->>U: forward (user = B)
    U->>DB: BEGIN
    U->>DB: DELETE follows (B, A)
    alt row deleted
        U->>DB: A.follower_count - 1
        U->>DB: B.following_count - 1
    end
    U->>DB: COMMIT
    U->>Redis: DEL user:{A}, user:{B}
    U-->>B: 200 following = false
```
Idempotent as well. A's posts already in `feed:B` are not removed eagerly. Feed Service filters out posts from authors B no longer follows at read time (see the filter step in Phase 4).

### List a user's posts: GET /v1/users/{userId}/posts
Helper endpoint for profile pages and tests. Reads straight from Postgres (no fan-out, no feed involved) using keyset pagination on `(created_at, id)`, served by the `(author_id, created_at desc)` index.
```mermaid
sequenceDiagram
    participant C as Client
    participant GW as API Gateway
    participant P as Posts Service
    participant U as Users Service
    participant DB as Postgres
    participant Redis

    C->>GW: GET /v1/users/{A}/posts?cursor=&limit=20
    GW->>P: forward (user = caller)
    P->>U: user A exists? (404 if not)
    P->>DB: SELECT posts WHERE author_id = A AND status = PUBLISHED AND (created_at, id) < cursor ORDER BY created_at DESC, id DESC LIMIT n+1
    DB-->>P: rows
    P->>Redis: GET user:{A} (cache-aside, DB on miss)
    P-->>C: 200 items, nextCursor
```

## Caching strategy
**Cache-aside** (Redis) for reads of post, user profile and follower data:
1. Read: check Redis → on miss, read Postgres → populate Redis with a 10-minute TTL.
2. Write: update Postgres first, then **invalidate** (delete) the cache key.
3. Feeds (`feed:{userId}`) are the exception: they are written directly by fan-out, not cache-aside, and are rebuildable from Postgres.
