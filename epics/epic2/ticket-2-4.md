# ticket-2-4 Follows ITs

**Epic:** E2 Follows · **Depends on:** [ticket-2-2](ticket-2-2.md), [ticket-2-3](ticket-2-3.md), [ticket-0-4](../epic0/ticket-0-4.md) (IT base), [ticket-1-3](../epic1/ticket-1-3.md) (`AuthHelper`, `jdbc` and `redis` in `AbstractIT`) · **Next:** E4 Posts / E5 Fan-out

## Goal
Integration tests in the `it` module for follow, unfollow, the follower and following lists, and the internal follower paging used by fan-out, against the real app, Postgres and Redis. This is the last ticket of E2.

## Scope
All tests extend `AbstractIT`, use the `dev` seed (ann has followers bob, cara, dan, finn; bob follows ann and cara; ann follows bob; eve follows nobody), and rely on `TestDataReset` after each test.

### Helpers added here
- `FollowHelper`: `follow(token, userId)`, `unfollow(token, userId)`, `followers(token, userId, limit, cursor)`, `following(...)`, built on the HTTP helpers of `AuthHelper`.
- `assertCountersMatchFollows()`: for every user, `follower_count` and `following_count` equal the real number of rows in `follows`. Every test class calls it in its own `@AfterEach`, which JUnit runs **before** the reset in `AbstractIT`.
- `BulkFollowers`: creates N extra users and N follows towards a given user with one SQL statement (`generate_series`), for the paging and cap tests. `TestDataReset` removes them.

### `FollowIT` (follow and unfollow)
- **Follow:** `eve` follows `ann` → `200` `{ following: true }`; the row exists; `ann.follower_count` 4 → 5 and `eve.following_count` 0 → 1; `GET /v1/users/{annId}` as eve shows `isFollowedByMe: true`.
- **Idempotent follow:** repeating the call, and following someone already followed in the seed (`bob` → `ann`), returns `200` with unchanged counters.
- **Unfollow:** `bob` unfollows `cara` → `200` `{ following: false }`; the row is gone; `cara.follower_count` 1 → 0 and `bob.following_count` 2 → 1.
- **Idempotent unfollow:** repeating it, and unfollowing someone never followed (`eve` → `ann` before following), returns `200` with unchanged counters.
- **Round trip:** follow then unfollow returns both counters to their starting values.
- **Direction:** `ann` and `bob` follow each other in the seed; unfollowing one direction leaves the other row in place.
- **Errors:** self-follow and self-unfollow → `400`; unknown id → `404`; malformed id → `400`; no token → `401`; all problem+json.
- **Cache eviction:** after `GET /v1/users/{annId}` caches her profile (`user:{annId}` present), a follow by eve removes both `user:{eveId}` and `user:{annId}`, and the next `GET` shows `followerCount` 5. The same holds for unfollow. A repeated (no-op) follow leaves the cached key in place.
- **Database safety net:** inserting a self-follow or a duplicate follow directly with SQL is rejected by the constraints.
- **Concurrency** (10 threads released together with a latch):
  - 10 identical follows (`finn` → `cara`) leave exactly one row and the counters raised by one;
  - 10 identical unfollows leave the counters lowered by one;
  - follows in both directions between `finn` and `cara` at once return `200`, create both rows and do not deadlock.

### `FollowListIT` (followers and following)
- **Contents:** followers of `ann` are exactly bob, cara, dan, finn (compare as sets), each with `id`, `username`, `avatarUrl` null, and `nextCursor` null. Following of `bob` is exactly ann and cara; following of `eve` is an empty list.
- **Newest first:** `eve` follows `ann`, `bob`, `cara` with a few milliseconds between calls; her following list returns cara, bob, ann.
- **Paging walk:** `limit=2` over ann's four followers gives pages of 2 and 2 with no repeats or gaps, and the last page has `nextCursor` null. `limit=1` over the same seed followers (which most likely share one `created_at`) also returns each exactly once, so the tie-break on user id works.
- **Stable under inserts:** read page 1 (`limit=2`) of ann's followers, let `eve` follow `ann`, read page 2 with the cursor: the union is the original four, with no duplicate and no missing user (eve, newer than the cursor, is not on page 2).
- **Millisecond precision:** two follows inserted by SQL with `created_at` values in the same millisecond but different microseconds are both returned across a `limit=1` walk, once each.
- **Cap and size:** with 60 extra followers of `ann` (64 in total), `limit=500` returns exactly 50 users and a cursor, and the second page returns the remaining 14.
- **Errors:** `limit=0` and `limit=-1` → `400`; a garbage `cursor`, and a valid Base64 string in the wrong format → `400`; unknown user → `404`; malformed id → `400`; no token → `401`; all problem+json.

### `FollowerLookupIT` (internal paging for fan-out)
The `FollowerLookup` bean is called directly in the test (it is a method call, not an endpoint).
- First page of ann's followers with `limit=2` returns the two lowest ids (bob, cara); passing the last id returns dan and finn; the next call returns an empty list.
- `afterFollowerId = null` starts from the beginning; a user with no followers (`eve`) and an unknown user return an empty list.
- With 1005 extra followers (via `BulkFollowers`), `limit=5000` returns exactly 1000 ids, ascending and unique, and walking the pages with the last id covers all 1009 followers once.

## Out of scope
- How follows affect the feed (ITs in E5 and E6): the read-time filter for unfollowed authors is tested in ticket-6-2 and ticket-6-3.
- Posts, media and anything from other epics.
- Load or performance testing; asserting that the queries use a particular index.

## Tasks
1. `FollowHelper`, `assertCountersMatchFollows()` and `BulkFollowers`.
2. Check that `TestDataReset` removes the bulk users and follows and restores the seed counters; extend it if not.
3. `FollowIT`, including the concurrency tests with a latch and a fixed thread pool.
4. `FollowListIT`.
5. `FollowerLookupIT`.
6. Verify the tests are order-independent (run twice and in shuffled order).

## Acceptance criteria
- `mvn verify` from `instagram-service/` passes with Docker running; all new ITs are green.
- Every test ends with the counters equal to the real number of `follows` rows.
- Running the IT suite twice in a row gives the same result; afterwards the database is back to the seed state (6 users, 6 follows, original counters, empty Redis), also after the bulk-data tests.
- Tests pass in any order (Failsafe run-order randomized once, by hand) and none relies on data from another test.
- The concurrency tests pass repeatedly (run the class several times in a row).
- `mvn test` still starts no containers.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- When this ticket is `DONE`, E2 is `DONE`: update the status in [epic-2.md](epic-2.md) and in the epic map in [epics.md](../../epics.md#epic-map).

## Things to be aware of
- **Seed follows probably share one `created_at`:** `now()` is the transaction start time, so ordering tests must not assert a time order among seed rows. The "newest first" test creates its own follows with small delays.
- **Concurrency tests can be flaky if the pool is too small or the server is slow:** use a fixed pool of 10, release all threads with a latch, and assert on the final database state, not on timing.
- **`BulkFollowers` writes SQL against the table columns:** a schema change in `users` or `follows` (for example a new `NOT NULL` column) breaks it; update it with the migration.
- **Bulk tests are the slowest in the suite:** the 1005-follower case inserts about a thousand rows and the reset has to remove them; keep it to one test.
- **`FollowerLookup` is tested by calling the bean, not over HTTP,** and the test does not check which index the query uses.
- **The `@AfterEach` order matters:** the counter check in each test class must run before the reset from `AbstractIT`; JUnit runs subclass `@AfterEach` methods first, which is why the check lives in the test classes.

## Implementation notes (in progress)
- **Helpers (`it` module):** `FollowHelper` (`follow`, `unfollow`, `followers`, `following`, `page(...)` parser, `assertCountersMatchFollows()`, `recomputeCounters()`), `BulkFollowers` (one `generate_series` statement, keeps `follower_count` and `following_count` consistent). `AbstractIT` exposes `follows`. `AuthHelper` gained `post(path, json, token)` and `delete(path, token)`.
- **`TestDataReset`** already removed the bulk users and follows and restored the seed counters; no change needed.
- **Counter check:** `FollowIT`, `FollowListIT` and `FollowerLookupIT` each call `assertCountersMatchFollows()` in their own `@AfterEach`, which runs before the reset in `AbstractIT`.
- **Tests:** `FollowIT` 14 (incl. 3 concurrency tests with a 10-thread pool and a latch), `FollowListIT` 8, `FollowerLookupIT` 3. `recomputeCounters()` is used by the same-millisecond test, which inserts follows with SQL.
- **`AuthHelper.loginWith`** now fails with the status and body of the login response instead of a bare status assertion, which makes setup failures readable.

### Verified by hand
- `mvn clean verify`: 9 `common`, 71 `users`, 17 `media` unit tests and 71 ITs, all green; `mvn test` starts no containers.
- Randomized order: the full suite ran 3 times with random class and method order, all green. A temporary test checking the seed state (6 users, 6 follows, original counters, no media or posts, empty Redis) ran at a random position each time and passed; it was removed afterwards.
- `FollowIT` ran 11 times in a row alone, green each time.
- Mutation checks: reversing the list `ORDER BY` fails 6 of 8 `FollowListIT` tests; raising `follower_count` by 2 fails 7 of 14 `FollowIT` tests (with unit tests skipped for that run; the unit test also catches it).
- One failure on the first run was never explained; see the open problem below.

### Open problem: login `400` in the first `FollowIT` run (cause unknown)
- **What happened:** the first time `FollowIT` ran (alone, `-Dit.test=FollowIT`), 13 of its 14 tests failed with `Status expected:<200 OK> but was:<400 BAD_REQUEST>` at `AuthHelper.loginWith` (the `POST /v1/auth/login` call in test setup), so the follow calls were never reached. The one test that did not fail did not need a login.
- **What I could not see:** at that time `loginWith` only asserted the status, so the response body (the problem+json `detail`) was not captured and I do not know why login returned `400`.
- **What I tried:** a temporary test that logged in as `eve` three times in a row returned `200` each time. After that, `loginWith` was changed to throw an error that includes the status and body. `FollowIT` then passed 11 times in a row alone, the full suite passed 3 times in random order and once more in the final `mvn clean verify`. The failure never came back.
- **Not verified:** whether it is a flaky timing or startup issue, something specific to that run (the compose stack had just been stopped with `docker compose stop` before it; the ITs use their own Testcontainers, so that is probably unrelated but I did not prove it), or a real bug in the login path.
- **If it happens again:** `loginWith` now prints the status and body of the failed login, which should show the cause. Check that first before changing anything.
