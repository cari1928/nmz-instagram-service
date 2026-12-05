# ticket-2-1 POST follow

**Epic:** E2 Follows · **Depends on:** [ticket-1-2](../epic1/ticket-1-2.md) (`Follow` entity, `UserProfileCache`), ticket-0-3 (`follows` table) · **Next:** ticket-2-2 DELETE follow

## Goal
An authenticated user can follow another user. The call is idempotent, and the follower and following counters stay correct even with concurrent requests.

## Scope
### Endpoint
As in [endpoints.md](../../endpoints.md#follows) and the [follow sequence diagram](../../design.md#follow-post-v1usersuseridfollow).

| Method | Path | Success | Errors (problem+json) |
|--------|------|---------|-----------------------|
| POST | `/v1/users/{userId}/follow` | `200` `{ "following": true }` | `400` following yourself or malformed id, `401`, `404` unknown user |

### Behavior
- The follower is the caller (`AuthenticatedUser`); `userId` is the user being followed.
- Check the target exists (`404` otherwise) and is not the caller (`400`). The database `CHECK` (`follower_id <> followee_id`) is the safety net.
- In **one transaction**:
  1. `INSERT INTO follows (follower_id, followee_id) ... ON CONFLICT DO NOTHING` and read the number of rows inserted.
  2. Only if a row was inserted: `follower_count + 1` on the followee and `following_count + 1` on the follower, as atomic `UPDATE users SET x = x + 1` statements (no read-modify-write).
- Following someone already followed is not an error: `200` `{ "following": true }`, counters untouched.
- The two `UPDATE`s run in a fixed order (lower user id first), so two users following each other at the same moment cannot deadlock.
- **After the transaction commits**, evict `user:{followerId}` and `user:{followeeId}` with `UserProfileCache.evict` (same reasoning as `updateMe` in ticket-1-2: evicting before the commit would let a concurrent reader re-cache the old counters).
- Following does not backfill the followee's older posts into the follower's feed (small version).

### Implementation notes
- Uses `JdbcClient` for the insert and the counter updates (as planned in [design.md](../../design.md)); both calls share the transaction through a `TransactionTemplate`, with the eviction outside it.
- A foreign-key violation (target deleted between the check and the insert) is mapped to `404`.

### Module layout (in `users`)
```
users/
  controller/FollowController              (DELETE is added in ticket-2-2)
  service/FollowService, impl/FollowServiceImpl
  dao/repository/FollowWriteRepository     (JdbcClient: insert, counter updates)
  dto/FollowResponse
```
- Reuses the `Follow` entity, `FollowRepository` and `UserProfileCache` from ticket-1-2.

## Out of scope
- Unfollow (ticket-2-2), follower and following lists (ticket-2-3).
- Follow requests, private accounts, blocking, notifications, rate limiting.
- Integration tests (ticket-2-4).

## Tasks
1. `FollowWriteRepository` with the idempotent insert and the two counter updates.
2. `FollowService` / `FollowServiceImpl`: validation, ordered updates inside the `TransactionTemplate`, eviction after commit.
3. `FollowController` and `FollowResponse`.
4. Unit tests (below).

## Unit tests (module only, no Spring context, no infra)
- Following yourself → bad request; unknown target → not found; neither touches the repository writes.
- New follow (insert returns 1): both counters incremented, response `following: true`.
- Already following (insert returns 0): no counter update, response `following: true`, no error.
- The counter updates run in ascending user-id order, whichever of the two users has the lower id.
- Both caches (`user:{follower}`, `user:{followee}`) are evicted after the transaction completes, and not when the insert returned 0.
- Foreign-key violation → not found.

## Acceptance criteria
Checked by hand with curl (docker compose + `app`), logged in as `eve` (follows nobody, seed counters 0/0):
- `POST /v1/users/{annId}/follow` returns `200` `{ "following": true }`; a row `(eve, ann)` exists; `ann.follower_count` goes from 4 to 5 and `eve.following_count` from 0 to 1.
- Repeating the call returns `200` and the counters stay the same.
- After a `GET /v1/users/{annId}` as eve (which caches ann's profile), a follow by another user shows the new `followerCount` on the next `GET` (cache evicted).
- `GET /v1/users/{annId}` as eve shows `isFollowedByMe: true`.
- Following yourself → `400`; unknown id → `404`; malformed id → `400`; no token → `401`; all problem+json.
- About 10 parallel identical requests (shell loop with `&`) leave exactly one row and the counters raised by one.
- Unit tests pass with `mvn test`.

## Definition of done
- Meets the acceptance criteria and was checked by hand; the seed data is restored afterwards (`docker compose down -v`, or reset the rows).
- Unit tests in the module; the integration tests come in ticket-2-4.

## Things to be aware of
- **Counters are denormalized:** they can drift from the real `follows` rows if a write ever bypasses this code path. No repair job exists in the small version.
- **Cache staleness:** another user's profile cached in Redis can show an old `followerCount` for up to 10 minutes unless both keys are evicted, which is why the eviction is part of this ticket.
- **No feed effect yet:** following only changes what future posts reach the follower once fan-out exists (E5); older posts are not backfilled.

## Implementation notes (in progress)
- **Layout:** `FollowController` (`POST /v1/users/{userId}/follow`, body ignored), `FollowService` / `FollowServiceImpl`, `FollowWriteRepository` (`JdbcClient`: `insertIfAbsent` with `ON CONFLICT DO NOTHING` returning the inserted-row count, `incrementFollowerCount`, `incrementFollowingCount`), `FollowResponse`. `Follow`, `FollowRepository` and `UserProfileCache` from ticket-1-2 are reused unchanged.
- **Order of checks:** self-follow (`400`) first, without touching the database; then the target existence check (`404`); then the transaction.
- **Counter order:** within the transaction the two `UPDATE`s run for the lower user id first (`UUID.compareTo`; any consistent total order avoids deadlocks).
- **Cache:** both profiles are evicted only after the `TransactionTemplate` returned (i.e. after commit), and only when the insert created a row. A repeated follow evicts nothing.
- **FK violation:** a `DataIntegrityViolationException` from the insert rolls the transaction back and maps to `404`.
- **Unit tests:** `FollowServiceImplTest` (8): self and unknown target touch nothing; new follow increments both counters; repeat follow leaves counters and caches alone; ascending-id order in both directions; evictions come after the commit (verified with a real `TransactionTemplate` over a mock transaction manager); FK violation is `404`, rolls back and does not evict.

### Verified by hand (docker compose + `app-0.0.1-SNAPSHOT-exec.jar`, curl)
- As `eve`: follow ann returned `200 {"following":true}`; row `(eve, ann)` created; `ann.follower_count` 4 to 5 and `eve.following_count` 0 to 1. Repeating it returned `200` with unchanged counters. `GET /v1/users/{annId}` as eve showed `isFollowedByMe: true`.
- Cache eviction: cara's profile was cached by a `GET` as eve (`followerCount` 1, key present); after ann followed cara the keys `user:{cara}` and `user:{ann}` were gone and eve saw `followerCount` 2. (Following someone who already follows, e.g. dan to ann, correctly changes and evicts nothing.)
- Self-follow `400`, unknown id `404`, malformed id `400`, no token `401`, all problem+json.
- 10 parallel identical requests (`finn` to `cara`): all `200`, exactly one row, counters raised by one. 10 parallel requests in each direction between `finn` and `cara` at once: all `200`, no deadlock, both edges present.
- After the runs every user's counters equalled the real `follows` row counts. Seed data was restored afterwards (6 follows, original counters, Redis flushed).
- `mvn clean verify`: 49 unit tests in `users` (plus `common`) and the existing ITs pass.
