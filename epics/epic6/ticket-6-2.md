# ticket-6-2 Feed ITs

**Epic:** E6 Feed · **Depends on:** [ticket-6-1](ticket-6-1.md), [ticket-5-2](../epic5/ticket-5-2.md) (`FeedReader`, `FanoutBarrier`, fan-out running in the shared context), [ticket-4-4](../epic4/ticket-4-4.md) (`PostFlow`, `BulkPosts`), [ticket-2-4](../epic2/ticket-2-4.md) (`FollowHelper`), [ticket-0-4](../epic0/ticket-0-4.md) (IT base), [ticket-1-3](../epic1/ticket-1-3.md) (`AuthHelper`) · **Next:** ticket-6-3 End-to-end scenario IT

## Goal
Integration tests in the `it` module for `GET /v1/feed`: shape, ordering, paging, filtering, hydration and caching, against the real app, Redis and Postgres.

## Scope
All tests extend `AbstractIT`, use the `dev` seed (bob follows ann and cara; ann follows bob; cara follows ann; eve follows nobody) and rely on `TestDataReset` after each test. The relay and the fan-out consumer run in the shared context.

Most tests build their feed **directly**: posts are inserted by SQL (no outbox row, so no fan-out is triggered) and entries are written into `feed:{userId}` with `FeedSeeder`, so each case is deterministic and needs no waiting. Only `FeedReadIT` goes through the real chain.

### Helpers added here
- `FeedSeeder`: `put(userId, postId, scoreMs)` and `putAll(...)` write ZSET entries into Redis.
- `FeedClient`: `feed(token, limit, cursor)` returns the parsed response; `walk(token, limit)` follows `nextCursor` until it is `null` and returns every item in order, with the number of pages.
- `BulkPosts` (from ticket-4-4) is extended so the caller can set each post's author, caption and `created_at`, which lets the feed score match the post's creation time. A variant creates posts with a chosen status (`PUBLISHED`, `PROCESSING`, `DELETED`).

### `FeedReadIT` (real chain, shape)
- `ann` publishes a post through the API; once fan-out is idle, `bob`'s feed returns it: `postId`, `author` (ann's id and username, `avatarUrl` null), `media` with the `1080` URL (downloads a valid JPEG without credentials), `caption`, `createdAt`; `nextCursor` is `null`. Items have no `status` and no `likeCount` field.
- `ann` sees her own post; `eve` gets `items: []` and a null cursor.
- Three posts by `ann` come back newest first.
- Errors: no token → `401`; `limit=0` and `limit=-1` → `400`; a garbage `cursor`, and a valid Base64 string in the wrong format → `400`; all problem+json.

### `FeedPagingIT` (controlled feeds)
- **Default and cap:** 25 entries for `bob` → no `limit` returns 20 items and a cursor, then 5 and a null cursor. With 60 entries, `limit=500` returns exactly 50.
- **Walk:** 45 entries, `limit=20` → pages of 20, 20 and 5 with no repeats or gaps, newest first, and a null cursor at the end. `limit=1` over three entries returns each exactly once.
- **Ties:** five entries with the same score are walked with `limit=2`; all five appear exactly once, in descending post-id order, including when a page boundary falls inside the tied group.
- **Stable under inserts:** after page 1, `ann` publishes a new post (a newer entry arrives at the top); page 2 (using the cursor) shows no duplicate and no missing post of the original set.
- **Scan limit:** 250 entries by `dan` (whom `bob` does not follow), newer than three by `ann`. The first request returns a short page (possibly empty) with a non-null cursor; continuing with the cursors returns exactly the three posts of `ann` once each, and the walk ends with a null cursor.

### `FeedFilterIT` (what the feed hides)
- **Unfollow:** `bob` sees ann's posts; after `bob` unfollows `ann` they are gone from the response, while their entries are still in `feed:{bob}` (checked with `FeedReader`); after he follows again they are back in the same order.
- **Own posts:** `ann` sees her own posts without following herself; a user never follows themselves, so this is the only way they appear.
- **Post state:** a `DELETED` post is hidden and its entry is removed from `feed:{bob}`; a `PROCESSING` post is hidden and its entry stays; an entry whose post does not exist is hidden and removed. Removal is checked with a short Awaitility wait, because it is best effort.
- **Mixed page:** valid and invalid entries interleaved with `limit=3` return three valid items in order (the service reads more than one chunk), and the walk of the whole feed returns every valid post exactly once.
- **Other authors:** entries of authors `bob` does not follow (for example `dan`) never appear, even if a feed contains them.

### `FeedCacheIT` (hydration)
- After the first read, `post:{id}` exists for each returned post with a TTL between 1 and 600 s, and `user:{authorId}` exists for the author.
- A caption changed directly in Postgres is not visible on the second read (served from the post cache), and is visible after the key is deleted.
- A rendition that is missing for a post does not fail the request: the item is returned with an empty `media` map.

## Out of scope
- The whole journey from upload to feed (ticket-6-3).
- Redis outage → `503` (the shared Redis container cannot be stopped between tests; covered by the unit tests and the manual acceptance of ticket-6-1).
- Counting database queries per request (batching is covered by the unit tests), load or performance testing.

## Tasks
1. `FeedSeeder`, `FeedClient`, and the `BulkPosts` extension.
2. `FeedReadIT`, `FeedPagingIT`, `FeedFilterIT`, `FeedCacheIT`.
3. Check that `TestDataReset` (with the fan-out barrier) leaves no `feed:*` keys and no posts behind.
4. Verify the tests are order-independent (run twice and in shuffled order), and run `FeedPagingIT` and `FeedFilterIT` several times in a row.

## Acceptance criteria
- `mvn verify` from `instagram-service/` passes with Docker running; all new ITs are green.
- Running the IT suite twice in a row gives the same result; afterwards Redis is empty, `posts`, `media` and `outbox_events` are empty and the seed users and follows are intact.
- Tests pass in any order (Failsafe run-order randomized once, by hand) and none relies on data created by another test.
- The paging and filter classes pass repeatedly (run them several times in a row).
- `mvn test` still starts no containers.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- The end-to-end scenario is the next ticket; E6 is done when ticket-6-3 is.

## Things to be aware of
- **The paging tests bypass fan-out on purpose:** entries and posts are written directly, so they test the read side only. The write side and the link between the two are covered by ticket-5-2 and ticket-6-3.
- **The scan-limit test assumes the default of 200 entries:** it seeds 250. If `app.feed.max-scan` changes, change the numbers with it.
- **Tie ordering depends on how Redis orders equal scores:** members come back in descending string order, and the test computes the expected order by sorting the post ids as strings, not as UUID values.
- **Best-effort removal is asynchronous from the test's point of view only if the implementation makes it so:** use a short Awaitility wait instead of asserting immediately.
- **Posts inserted by SQL carry no outbox row,** so no event is published for them; the reset still removes them.
- **Tests that publish through the API trigger fan-out,** so they rely on the barrier in `TestDataReset` to avoid leaking entries into the next test.
- **The `503` case is not covered by an IT** for the same reason as in ticket-5-2: Redis is shared.

## Deviations
- Added `AbstractFeedIT` (shared `FeedClient`, `FeedSeeder`, `FeedReader` setup and the `seedPost`/`seedPosts` builders), which the ticket did not list.
- `BulkPosts` got a new `insert(jdbc, author, caption, createdAt, status)` overload instead of extending the existing methods.
- Not demonstrated: shuffled-order and run-twice checks, the post-suite empty-Redis check, and `mvn test` starting no containers.
- `FeedPagingIT` and `FeedFilterIT` were run three more times in separate `mvn verify` runs, all green.
