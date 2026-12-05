# ticket-4-4 Posts and outbox ITs

**Epic:** E4 Posts · **Depends on:** [ticket-4-2](ticket-4-2.md), [ticket-4-3](ticket-4-3.md), [ticket-3-2](../epic3/ticket-3-2.md) (`ImageFixtures`, `MediaFlow`), [ticket-0-4](../epic0/ticket-0-4.md) (IT base), [ticket-1-3](../epic1/ticket-1-3.md) (`AuthHelper`) · **Next:** E5 Fan-out

## Goal
Integration tests in the `it` module for creating and reading posts, the outbox, the relay to Kafka, and the user's posts list, against the real app, Postgres, Redis, Kafka and the S3 store. This is the last ticket of E4.

## Scope
All tests extend `AbstractIT`, use the `dev` seed and rely on `TestDataReset` after each test. **The outbox relay stays enabled in every IT** (see "Things to be aware of"), with `app.outbox.poll-interval` set to 100 ms in `AbstractIT` so publishing is quick. Tests therefore never assume an outbox row is still unpublished.

### Helpers added here
- `PostFlow`: gives a user a `READY` media item (`MediaFlow` + `ImageFixtures`), creates a post (`Idempotency-Key` included), and reads one.
- `TopicReader`: a plain Kafka consumer on the shared broker with a fresh group id and `earliest` offsets; it returns records with key, value, headers and partition, and can wait (Awaitility) for records matching given post ids. The topic keeps old messages across tests, so tests always filter by their own post ids.
- `BulkPosts`: inserts N media rows and N posts for a given author with SQL (`generate_series`), for the paging and cap tests.
- `TestDataReset` (check, extend if needed): empties `outbox_events`, `posts` and `media`, the bucket prefixes, and Redis.

### `PostCreateIT` (create, outbox, idempotency)
- **Create:** `ann` posts a `READY` media item → `201` with `status: PUBLISHED`. The post row has the right author, media, caption, status and idempotency key. Exactly one outbox row exists for it: type `PostPublished`, `aggregate_id` = post id, payload with `postId`, `authorId`, `createdAt` matching the post, and eventually `published = true`.
- **Idempotent replay:** the same key and media again → `200` with the same `postId`; still one post and one outbox row.
- **Conflicts:** same key with another `READY` media of ann's → `409`; the same media with a new key → `409`; none of these leaves an extra post or outbox row.
- **Key scope:** `bob` can use the same `Idempotency-Key` as ann for his own media → `201`.
- **Media checks:** another user's media → `404`; media still `UPLOADING` → `409`; unknown media id → `404`; missing `mediaId` → `400`.
- **Validation:** missing or non-UUID `Idempotency-Key` → `400`; caption of 2201 characters → `400`, 2200 → `201`; a post without caption → `201`; no token → `401`; all errors are problem+json.
- **Concurrency** (10 threads released together):
  - 10 identical creates (same key) → exactly one post and one outbox row; one `201` and nine `200` with the same `postId`;
  - 10 creates with different keys for the same media → exactly one `201`, the rest `409`, one post, one outbox row.

### `PostReadIT` (`GET /v1/posts/{id}`)
- `bob` reads ann's post: `postId`, `author` (ann, `avatarUrl` null), `media` with the `1080` URL, `caption`, `status`, `createdAt`. The URL downloads a valid JPEG without credentials.
- **Cache-aside:** after the first read `post:{id}` exists with a TTL between 1 and 600 s; a caption changed directly in Postgres is not visible on the next read (served from cache) and becomes visible after the key is deleted.
- **Visibility:** a post set to `DELETED` by SQL → `404` (after clearing its cache key, since SQL bypasses invalidation); a post set to `PROCESSING` → `404` for bob and `200` for ann.
- Unknown id → `404`; malformed id → `400`; no token → `401`.

### `UserPostsIT` (`GET /v1/users/{id}/posts`)
- **Contents and order:** three posts by ann created with a few milliseconds between them → returned newest first; items have `postId`, author, `media`, `caption`, `createdAt` and no `status`; `nextCursor` is null.
- **Paging walk:** `limit=1` returns each post exactly once, newest to oldest, with a null cursor on the last page. A post created between page 1 and page 2 does not duplicate or drop any post of the original set.
- **Empty:** `eve` has no posts → empty `items`, null cursor.
- **Filtering:** `DELETED` and `PROCESSING` posts (by SQL) are not listed, even for their author.
- **Millisecond precision:** two posts inserted by SQL with `created_at` in the same millisecond but different microseconds are both returned across a `limit=1` walk, once each.
- **Cap:** with 60 extra posts by ann (63 in total), `limit=500` returns exactly 50 and a cursor, and the second page returns the remaining 13.
- **Errors:** `limit=0` and `limit=-1` → `400`; a garbage `cursor`, and a valid Base64 string in the wrong format → `400`; unknown user → `404`; malformed id → `400`; no token → `401`.

### `OutboxRelayIT` (relay to Kafka)
- **Delivery:** one post → within the Awaitility timeout the outbox row is `published = true` and one record is on `post-published` with key = ann's id, a JSON value (parsed, not compared as a string) with `postId`, `authorId`, `createdAt`, and header `eventId` = the outbox row id.
- **Order and partition:** five posts by ann created one after another arrive in creation order and all on the same partition; a post by bob has key = bob's id.
- **Batching:** 25 unpublished outbox rows inserted by SQL with batch size 10 → all are published, and each `eventId` appears exactly once on the topic.
- **Poison row (documents known behavior):** an unpublished row of unknown type, created earlier than a valid one, is not published and blocks the valid row behind it; after deleting it the valid row is published.

## Out of scope
- The fan-out consumer and feeds (E5, E6 ITs).
- Kafka outage and two-relay-instances scenarios: they need control of the Kafka container or a second app, so they stay in the manual acceptance of ticket-4-2.
- Load or performance testing; asserting which indexes the queries use.

## Tasks
1. `PostFlow`, `TopicReader`, `BulkPosts`; set `app.outbox.poll-interval` in `AbstractIT`.
2. Check `TestDataReset` empties `outbox_events`, `posts`, `media`, the bucket and Redis; extend it if not.
3. `PostCreateIT`, including the concurrency tests with a latch and a fixed pool.
4. `PostReadIT`.
5. `UserPostsIT`.
6. `OutboxRelayIT`.
7. Verify the tests are order-independent (run twice and in shuffled order).

## Acceptance criteria
- `mvn verify` from `instagram-service/` passes with Docker running; all new ITs are green.
- Running the IT suite twice in a row gives the same result; afterwards `posts`, `media` and `outbox_events` are empty, the bucket has no objects, Redis is empty and the seed users and follows are intact.
- Tests pass in any order (Failsafe run-order randomized once, by hand), and none relies on data created by another test or on old messages in the topic.
- The concurrency tests pass repeatedly (run the class several times in a row).
- `mvn test` still starts no containers.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- When this ticket is `DONE`, E4 is `DONE`: update the status in [epic-4.md](epic-4.md) and in the epic map in [epics.md](../../epics.md#epic-map).

## Things to be aware of
- **The relay cannot be switched off per test class:** Spring caches test contexts and a cached context keeps its scheduled relay running against the shared database, so a second context with `app.outbox.relay.enabled=false` would not stop the first one from publishing rows. That is why every IT runs with the relay on and none asserts that a row is still unpublished. The flag stays covered by the unit test in ticket-4-2.
- **Failsafe must not run classes in parallel:** the poison-row test blocks the relay for every event behind it until it is deleted.
- **The Kafka topic is never reset:** old messages from earlier tests stay, so every assertion filters by the ids created in that test.
- **Message values have `jsonb` spacing:** parse the JSON; do not compare the string to what was written.
- **Atomicity is only tested indirectly:** a rollback after the post insert cannot be injected in the real app, so the tests check that conflicts and failed requests leave no extra post or outbox row.
- **A post set to `DELETED` by SQL still sits in the post cache** until the key expires or is deleted; the tests clear the key explicitly.
- **`BulkPosts` writes SQL against the table columns:** a schema change in `posts` or `media` breaks it and must be reflected there. Posts need a unique media row each, so the bulk helper creates both.
- **Timing:** relay-dependent assertions use Awaitility with a generous timeout (about 10 s) instead of sleeps.
