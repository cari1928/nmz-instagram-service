# ticket-2-3 List followers / following

**Epic:** E2 Follows · **Depends on:** [ticket-2-1](ticket-2-1.md) (follows are created), [ticket-1-2](../epic1/ticket-1-2.md) (users, auth) · **Next:** ticket-2-4 Follows ITs

## Goal
An authenticated user can page through any user's followers and through the users they follow. The same ticket provides the internal follower paging that fan-out (ticket-5-1) uses.

## Scope
### Public endpoints
As in [endpoints.md](../../endpoints.md#users). All require a token.

| Method | Path | Success | Errors (problem+json) |
|--------|------|---------|-----------------------|
| GET | `/v1/users/{userId}/followers?cursor=&limit=20` | `200` `{ users: [{ id, username, avatarUrl }], nextCursor }` | `400` malformed id, invalid cursor or `limit` below 1, `401`, `404` unknown user |
| GET | `/v1/users/{userId}/following?cursor=&limit=20` | same shape | same errors |

- `avatarUrl` is always `null` (avatars are out of the small version).
- Order: **newest follow first**. `limit` defaults to 20 and is capped at 50 (decision #16); `limit` below 1 → `400`.
- `nextCursor` is `null` on the last page. The cursor is opaque: Base64 of `epochMs:userId` (decision #13 style), where `epochMs` is the follow's `created_at` truncated to milliseconds and `userId` is the listed user's id. Clients must not parse it. An undecodable cursor → `400`.
- Any authenticated user can list any user's followers and following (no private accounts).

### Query (`JdbcClient`, keyset pagination)
- Followers of A: `follows f JOIN users u ON u.id = f.follower_id WHERE f.followee_id = :A`; following of A: `JOIN users u ON u.id = f.followee_id WHERE f.follower_id = :A`.
- Sort and keyset on `(date_trunc('milliseconds', f.created_at), u.id)` descending, so the comparison uses the same precision as the cursor and ties (rows with the same timestamp, e.g. the seed follows) are broken by user id.
- Fetch `limit + 1` rows: if the extra row exists there is a next page, and the cursor is built from the last row returned.
- Not cached: only profiles use cache-aside.

### Internal follower paging (for fan-out)
- Not an HTTP endpoint in the small version: a public interface in `users`, `FollowerLookup`, called by the `fanout` module. (The `/internal/v1/users/{userId}/followers` endpoint in [endpoints.md](../../endpoints.md#phase-3-fan-out-internal) is the large-scale shape of the same call.)
- `List<UUID> findFollowerIds(UUID followeeId, UUID afterFollowerId, int limit)`: keyset on `follower_id` ascending, IDs only, `limit` capped at 1000. The caller passes the last id it received as `afterFollowerId` (`null` for the first page) and stops on a page shorter than `limit`.
- Served by the `(followee_id, follower_id)` index created in ticket-0-3.

### Shared pieces and module layout
- `common/utilities`: `PageCursor` (encode / decode `epochMs:uuid`, invalid input → `BadRequestException`), reusable by the posts and feed tickets.
```
users/
  controller/FollowController            (two GET mappings added)
  service/FollowService                  (listFollowers, listFollowing)
  service/FollowerLookup, impl/FollowerLookupImpl
  dao/repository/FollowQueryRepository   (JdbcClient: list pages, follower id pages)
  dto/FollowListResponse, FollowUserItem
```

## Out of scope
- Counts (already on the profile), search inside the lists, `isFollowedByMe` per item.
- An HTTP internal endpoint, and the fan-out consumer itself (ticket-5-1).
- Integration tests (ticket-2-4).

## Tasks
1. `PageCursor` in `common`.
2. `FollowQueryRepository` with the two list queries and the follower-id page query.
3. `FollowService.listFollowers` / `listFollowing` (user exists check, limit rules, `limit + 1`, cursor) and the two `GET` mappings.
4. `FollowerLookup` and its implementation.
5. Unit tests (below).

## Unit tests (module only, no Spring context, no infra)
- `PageCursor`: round trip; garbage, wrong format and a non-UUID id → bad request.
- Lists: default limit 20; limit above 50 capped to 50; limit 0 or negative → bad request; unknown user → not found, without querying the lists.
- Paging: with `limit + 1` rows returned, the extra row is dropped and `nextCursor` encodes the last returned row; with `limit` or fewer rows `nextCursor` is `null`; empty result → empty list and `null` cursor.
- The decoded cursor is what the repository receives as the keyset position.
- `FollowerLookup`: passes `afterFollowerId` and the limit through, caps the limit at 1000, returns the ids in the order given.
- (The SQL itself, ordering and keyset behavior are exercised in ticket-2-4.)

## Acceptance criteria
Checked by hand with curl (docker compose + `app`), logged in as `eve`, with the seed data (ann has followers bob, cara, dan, finn; bob follows ann and cara):
- `GET /v1/users/{annId}/followers` returns 4 users, each with `id`, `username`, `avatarUrl: null`, and `nextCursor: null`.
- With `limit=2` the first page has 2 users and a `nextCursor`; the next request with that cursor returns the other 2 and `nextCursor: null`; no user repeats or is missing.
- `GET /v1/users/{bobId}/following` returns `ann` and `cara`; `GET /v1/users/{eveId}/following` returns an empty list.
- After `eve` follows `ann`, eve appears first in ann's followers (newest first). A follow made between page 1 and page 2 does not duplicate or drop any user of the original set.
- `limit=500` returns at most 50 users; `limit=0` → `400`; a garbage `cursor` → `400`; unknown user → `404`; malformed id → `400`; no token → `401`; all problem+json.
- Unit tests pass with `mvn test`.
- `FollowerLookup` has no endpoint to call by hand; its behavior is checked by the unit tests here and by the ITs in ticket-2-4 (and again in ticket-5-1).

## Definition of done
- Meets the acceptance criteria and was checked by hand; the seed data is restored afterwards (`docker compose down -v`, or reset the rows).
- Unit tests in the module; the integration tests come in ticket-2-4.

## Things to be aware of
- **The seed follows probably share one `created_at`:** Postgres `now()` is the transaction start time, so rows inserted by one Liquibase changeSet tie, and the order among them falls to user id descending. Do not assert a time-based order on the seed rows.
- **Millisecond cursors:** `created_at` has microsecond precision in Postgres, so the query truncates it to milliseconds to match the cursor. Two follows in the same millisecond are ordered by user id, which stays stable.
- **Sorting by time is not covered by an index:** the existing indexes are on `(followee_id, follower_id)` and the primary key. For a user with very many followers a `(followee_id, created_at DESC, follower_id)` index would be needed; not added in the small version.
- **The lists are not cached and can disagree with the counters** if the denormalized counters ever drift.
- **`FollowerLookup` is a method call, not HTTP:** in the large-scale plan it becomes the internal endpoint, and its pages of 1000 are what bound each fan-out batch.
- **`PageCursor` lives in `common`:** posts (ticket-4-3) and feed (ticket-6-1) use `epochMs:postId` cursors and should reuse it rather than write their own.

## Implementation notes (in progress)
- **Controller paths:** `FollowController` is now mapped at `/v1/users/{userId}` and each method has its own suffix (`/follow` for POST and DELETE, `/followers` and `/following` for the GETs); a class-level `/follow` prefix could not also serve the two list paths.
- **`PageCursor`** (`common/utilities`): record `(epochMs, id)`; `encode()` is URL-safe Base64 without padding of `epochMs:uuid`; `decode()` throws `BadRequestException` for anything that is not that format.
- **`FollowQueryRepository`** (`JdbcClient`): sorts and compares on `floor(extract(epoch from created_at) * 1000)::bigint` (an exact millisecond value, no timestamp conversion), with the row comparison `(ms, u.id) < (:ms, :cursorId)` and `ORDER BY ms DESC, u.id DESC`. The follower id page is `follower_id > :after ORDER BY follower_id ASC LIMIT :limit`. Column names in the SQL are constants chosen by the code, never request input.
- **Order of checks in the list calls:** `limit` and `cursor` are validated first (`400`), then the user's existence (`404`), then the query. `limit` defaults to 20, is capped at 50, and below 1 is `400`.
- **`FollowerLookup`** is a public interface in `users.service` with `FollowerLookupImpl`; the limit is capped at 1000 and a limit below 1 throws `IllegalArgumentException` (internal caller, not an HTTP error).
- `FollowServiceImpl` now also takes `FollowQueryRepository`; the list logic is one private `list(...)` shared by followers and following.
- **Unit tests:** `PageCursorTest` (3), `FollowListTest` (9), `FollowerLookupImplTest` (4). The SQL itself is exercised by the ITs in ticket-2-4.

### Verified by hand (docker compose + `app-0.0.1-SNAPSHOT-exec.jar`, curl, as `eve`)
- `GET /v1/users/{annId}/followers`: 4 users (finn, dan, cara, bob), each with `id`, `username`, `avatarUrl: null`, `nextCursor: null`. As expected the seed rows tie on `created_at`, so they come back in descending user id order.
- `limit=2`: first page `finn, dan` with a `nextCursor`; the second page (cursor from page 1) `cara, bob` with `nextCursor: null`; nothing repeated or missing.
- A follow made between the two page requests (eve follows ann) did not duplicate or drop any user of the original set on page 2; a fresh request then listed eve first (newest first).
- `bob/following` returned `cara` and `ann`; `eve/following` returned an empty list (checked after undoing eve's follow of ann).
- `limit=500` is accepted and returns all available users (only 5 exist, so the 50 cap itself is covered by the unit test, not by hand).
- `limit=0` `400`, garbage `cursor` `400`, unknown user `404`, malformed id `400`, no token `401`, all problem+json.
- `mvn clean verify`: 71 unit tests in `users` plus 9 in `common`, and the existing ITs pass. Seed data restored afterwards (6 follows, original counters, Redis flushed).
