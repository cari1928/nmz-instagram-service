# ticket-6-1 Read feed

**Epic:** E6 Feed · **Depends on:** [ticket-5-1](../epic5/ticket-5-1.md) (feeds exist in Redis), [ticket-4-1](../epic4/ticket-4-1.md) (`PostCache`, `AuthorSummary`), [ticket-4-3](../epic4/ticket-4-3.md) (`PostListItem`, batch media lookup, `PageCursor`), [ticket-2-3](../epic2/ticket-2-3.md) · **Next:** ticket-6-2 Feed ITs

## Goal
An authenticated user can read their feed: the posts of the people they follow and their own, newest first, one page at a time. The page is read from Redis, filtered, hydrated and returned. This is Phase 4 of [design.md](../../design.md#phase-4-b-reads-the-feed).

## Scope
### Endpoint
As in [endpoints.md](../../endpoints.md#phase-4-read-feed).

| Method | Path | Success | Errors (problem+json) |
|--------|------|---------|-----------------------|
| GET | `/v1/feed?cursor=&limit=20` | `200` `{ items: [...], nextCursor }` | `400` invalid cursor or `limit` below 1, `401`, `503` Redis unavailable |

- The feed is always the caller's own (`AuthenticatedUser`); there is no user parameter.
- Each item has the shape of `PostListItem` from ticket-4-3 (`postId`, `author { id, username, avatarUrl }`, `media`, `caption`, `createdAt`), reused so the feed and the user's posts list stay identical. In the small version `avatarUrl` is `null` and `media` has the single `1080` URL.
- `limit` defaults to 20, capped at 50 (decision #16), below 1 → `400`. `nextCursor` is `null` when there is nothing more to read. A user with no `feed:{id}` key gets an empty list.
- Cursor: opaque Base64 of `epochMs:postId` (decision #13), built and parsed with `PageCursor`.

### Reading the page from Redis
- The feed is the ZSET `feed:{userId}` (member = post id, score = `createdAt` in epoch milliseconds, written by ticket-5-1). The key name comes from one shared constant in `common`, used by fan-out and by this ticket, so the two cannot drift apart.
- Order: newest first (`ZREVRANGEBYSCORE`). Entries with the same score are ordered by post id (descending), so the keyset position is `(score, postId)`: starting from the cursor's score, entries with the same score and a post id at or after the cursor's are skipped, because they were already returned.
- The page is read in chunks of `limit + 1` entries, with an offset, until enough items survive the filters or the list is exhausted.

### Filtering (the page may need several chunks)
1. **Unfollowed authors (decision #12):** one batched query per chunk: which of the authors in the chunk does the caller follow? Posts by the caller themselves always stay. Posts by anyone else are dropped. This is how an unfollow hides posts that fan-out already delivered; a later re-follow shows them again if they are still in the list.
2. **Post state:** only `PUBLISHED` posts stay. A post that no longer exists, or is `DELETED`, is dropped and its entry is removed from `feed:{userId}` (`ZREM`, best effort, errors ignored).
3. **Scan limit:** at most `app.feed.max-scan` entries (default 200) are examined per request. If the limit is reached before the page is full, the page is returned short.
- `nextCursor` is built from the **last entry examined**, not the last item returned, so the next request continues after the filtered-out entries instead of re-reading them. It is `null` only when the list is exhausted.

### Hydration (batched, per page)
- **Posts:** one batched lookup by id with cache-aside through `PostCache` (`post:{id}`, 10 minutes): caption, status, author id, `createdAt`, media id and rendition keys. Misses are read from Postgres in one query and cached. Added to `posts`: a batch method (for example `PostService.findByIds`), because `feed` must not touch `posts` tables or its repository.
- **Authors:** one batched `findAuthors(ids)` from `users` (cache-aside `user:{id}`).
- **Media URLs:** built from the rendition keys with the media URL builder; the batch media lookup from ticket-4-3 is used only for posts whose cache entry lacks the keys.
- **Follow check:** a new read-only method in `users` (for example `FollowingLookup.findFollowedAmong(followerId, candidateIds)`), one query for the whole chunk.

### Errors and failures
- A Redis failure while reading `feed:{userId}` returns `503` problem+json (a new `ServiceUnavailableException` in `common`, mapped by the shared handler). There is no database fallback in the small version.
- Redis errors inside the post and user caches are swallowed, as in tickets 1-2 and 4-1 (they look like misses).

### Module layout (in `feed`)
```
feed/
  controller/FeedController
  service/FeedService, impl/FeedServiceImpl          (chunk loop, filters, cursor)
  service/helpers/FeedReader                         (Redis ZSET reads, ZREM cleanup)
  service/helpers/FeedProperties                     (max-scan)
  dto/FeedResponse
```
- The feed is **not cached** as a whole; only posts and users are.

## Out of scope
- Ranking: the order is purely by time (the large-scale plan has a ranking service).
- Merging celebrity posts (hybrid pull), backfilling a new follower's feed, rebuilding a feed from Postgres.
- Likes and comments (no `likeCount` field), seen/unread tracking.
- Integration tests (ticket-6-2) and the end-to-end scenario (ticket-6-3).

## Tasks
1. Shared `feed:{id}` key constant in `common` (and switch fan-out to it).
2. `ServiceUnavailableException` in `common` and its mapping to `503`.
3. In `posts`: batch lookup by ids with cache-aside. In `users`: `findFollowedAmong`.
4. `FeedReader` and `FeedServiceImpl` (chunk loop, keyset, filters, cleanup, hydration, cursor).
5. `FeedController`, `FeedResponse`, `FeedProperties`.
6. Unit tests (below).

## Unit tests (module only, no Spring context, no infra)
- Limit rules: default 20, capped at 50, below 1 → bad request; invalid cursor → bad request.
- Empty or missing feed → empty items and `null` cursor.
- Filtering: posts of followed authors kept, the caller's own posts kept, posts of unfollowed authors dropped; `DELETED` and `PROCESSING` posts dropped; a post missing from the database dropped; dropped stale entries are removed from Redis, and a failure of that removal does not fail the request.
- Chunk loop: filtered entries trigger another chunk until the page is full; stops at the end of the list (`null` cursor); stops at `max-scan` with a short page and a non-null cursor; the cursor comes from the last entry examined.
- Tie handling: entries with the same score as the cursor are skipped or kept according to the post id, so a page never repeats or loses an entry.
- Hydration is batched: one follow lookup per chunk, one post lookup and one author lookup per page; the items have the `PostListItem` shape with media URLs built from the rendition keys.
- Redis failure on the feed read → `ServiceUnavailableException`.
- (Redis commands and SQL are exercised in ticket-6-2.)

## Acceptance criteria
Checked by hand with curl (docker compose + `app`), with posts created by `ann` through the ticket-4-1 flow and fan-out running:
- As `bob`, `GET /v1/feed` returns ann's posts newest first, each with author `ann`, caption, `createdAt` and a `1080` media URL that downloads a valid image; `nextCursor` is `null` when everything fits.
- As `ann`, her own posts appear; as `eve` (follows nobody), `items` is empty with a `null` cursor.
- With three posts and `limit=1`, following the cursors returns each post once, newest to oldest, and the last page has a `null` cursor; a post created between the pages does not duplicate or drop any post of the original set.
- After `bob` unfollows `ann` the feed no longer shows her posts (they are still in Redis); after he follows again they are back.
- A post set to `DELETED` by SQL disappears from the feed, and its entry is gone from `feed:{bob}`.
- With 100 entries of posts by an author `bob` does not follow placed in front of ann's posts (written with `redis-cli`, using real post ids by `dan`), the request still returns ann's posts if they are within the scan limit, and returns a short page with a cursor if they are not.
- `limit=0` → `400`; a garbage `cursor` → `400`; no token → `401`; with Redis stopped → `503`; all problem+json.
- Unit tests pass with `mvn test`.

## Definition of done
- Meets the acceptance criteria and was checked by hand; test data and feeds are cleaned up afterwards.
- Unit tests in the module; the integration tests come in ticket-6-2.

## Things to be aware of
- **Pages can be short:** posts are filtered after they are read, so a page may hold fewer than `limit` items while `nextCursor` is not `null`. The FE (ticket-9-2) must keep working with short pages and even an empty page that still has a cursor.
- **The cursor follows the entries examined, not the items returned,** which is what lets filtered entries be skipped without being re-read.
- **Unfollowing only hides posts:** the entries stay in Redis until they are trimmed away (about 800 per feed), and a re-follow shows the old posts again.
- **Same-score ordering relies on Redis ordering ties by member:** that is why the keyset uses the post id as a tie-breaker; do not assume ties are rare (posts created in the same millisecond, bulk-inserted test data).
- **No database fallback:** if Redis is down the feed is down (`503`); rebuilding a feed from `follows` and `posts` is not part of the small version.
- **Author profiles and posts come from caches with a 10-minute TTL,** so a renamed user or an edited post can look stale in the feed for a while.
- **The feed lags a post by a second or two:** outbox relay, Kafka and fan-out all run asynchronously.
- **Reverse-chronological only:** no ranking, so a very active author dominates the top of the feed.
- **Key name must stay in sync with fan-out:** both now use the shared constant from `common`; a change to the key format breaks reads and writes at once.
