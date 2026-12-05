# ticket-2-2 DELETE follow

**Epic:** E2 Follows · **Depends on:** [ticket-2-1](ticket-2-1.md) (`FollowWriteRepository`, `FollowService`, `FollowController`) · **Next:** ticket-2-3 List followers / following

## Goal
An authenticated user can unfollow another user. The call is idempotent, and the counters stay correct even with concurrent requests.

## Scope
### Endpoint
As in [endpoints.md](../../endpoints.md#follows) and the [unfollow sequence diagram](../../design.md#unfollow-delete-v1usersuseridfollow).

| Method | Path | Success | Errors (problem+json) |
|--------|------|---------|-----------------------|
| DELETE | `/v1/users/{userId}/follow` | `200` `{ "following": false }` | `400` unfollowing yourself or malformed id, `401`, `404` unknown user |

### Behavior
- The follower is the caller (`AuthenticatedUser`); `userId` is the user being unfollowed.
- Same validation as ticket-2-1: unknown target → `404`, target = caller → `400`.
- In **one transaction**:
  1. `DELETE FROM follows WHERE follower_id = ? AND followee_id = ?` and read the number of rows deleted.
  2. Only if a row was deleted: decrement `follower_count` on the followee and `following_count` on the follower with atomic `UPDATE users SET x = GREATEST(x - 1, 0)` statements (the floor of 0 protects against any drift).
- Unfollowing someone you do not follow is not an error: `200` `{ "following": false }`, counters untouched.
- The two `UPDATE`s run in ascending user-id order (same rule as ticket-2-1), so concurrent follows and unfollows between the same pair cannot deadlock.
- **After the transaction commits**, evict `user:{followerId}` and `user:{followeeId}` with `UserProfileCache.evict`.
- Posts of the followee that already sit in the follower's `feed:{id}` are **not** removed; the feed filters unfollowed authors at read time (ticket-6-1).

### Module layout (in `users`)
- Add `delete` to `FollowWriteRepository`, `unfollow` to `FollowService` / `FollowServiceImpl`, and the `DELETE` mapping to `FollowController`. Reuses `FollowResponse`.
- The validation, ordering and eviction code from ticket-2-1 is shared between follow and unfollow rather than copied.

## Out of scope
- Follower and following lists (ticket-2-3).
- Removing the followee's posts from the follower's feed (handled at read time, ticket-6-1).
- Integration tests (ticket-2-4).

## Tasks
1. `FollowWriteRepository.delete` returning the rows deleted, and the two decrement statements with the floor of 0.
2. `FollowServiceImpl.unfollow`, sharing validation, ordered updates and post-commit eviction with `follow`.
3. `DELETE` endpoint in `FollowController`.
4. Unit tests (below).

## Unit tests (module only, no Spring context, no infra)
- Unfollowing yourself → bad request; unknown target → not found; neither touches the repository writes.
- Existing follow (delete returns 1): both counters decremented, response `following: false`.
- Not following (delete returns 0): no counter update, response `following: false`, no error.
- The counter updates run in ascending user-id order, whichever of the two users has the lower id.
- Both caches are evicted after the transaction completes, and not when the delete returned 0.
- The decrement statements use the floor of 0 (verified on the repository's SQL).

## Acceptance criteria
Checked by hand with curl (docker compose + `app`), logged in as `bob` (seed: bob follows ann and cara):
- `DELETE /v1/users/{caraId}/follow` returns `200` `{ "following": false }`; the row `(bob, cara)` is gone; `cara.follower_count` goes from 1 to 0 and `bob.following_count` from 2 to 1.
- Repeating the call returns `200` and the counters stay the same.
- Unfollowing a user bob never followed (e.g. `eve`) returns `200` and changes nothing.
- A follow followed by an unfollow of the same user returns both counters to their starting values.
- After a `GET /v1/users/{caraId}` (which caches her profile), the unfollow makes the next `GET` show the new `followerCount` (cache evicted); `isFollowedByMe` shows `false` for bob.
- Unfollowing yourself → `400`; unknown id → `404`; malformed id → `400`; no token → `401`; all problem+json.
- About 10 parallel identical `DELETE` requests leave the counters lowered by exactly one.
- Unit tests pass with `mvn test`.

## Definition of done
- Meets the acceptance criteria and was checked by hand; the seed data is restored afterwards (`docker compose down -v`, or reset the rows).
- Unit tests in the module; the integration tests come in ticket-2-4.

## Things to be aware of
- **The feed is not touched:** entries already pushed to the follower's `feed:{id}` stay there until trimmed or filtered at read time, so the follower can briefly keep seeing old posts if the read-time filter (ticket-6-1) is not in place yet.
- **Counters are denormalized:** the floor of 0 hides drift instead of fixing it; no repair job exists in the small version.
- **Cache staleness:** other users' cached profiles show an old count for up to 10 minutes unless both keys are evicted, which is why eviction is part of this ticket.

## Implementation notes (in progress)
- **Shared code path:** `FollowServiceImpl.follow` and `unfollow` both call one private `change(followerId, followeeId, follow)` (validation, `TransactionTemplate`, post-commit eviction) and `apply(...)` (the write plus the ordered counter updates), so the two endpoints cannot drift apart. Only the messages differ (`You cannot follow yourself` / `You cannot unfollow yourself`).
- **Repository:** `FollowWriteRepository` gained `deleteIfPresent` (returns rows deleted), `decrementFollowerCount` and `decrementFollowingCount` (`GREATEST(x - 1, 0)`). `FollowController` gained the `@DeleteMapping` on the same path.
- **Unit tests:** `FollowServiceImplTest` now has 14 tests (6 new for unfollow: self, unknown target, existing follow, not following, ordering both directions, eviction after commit). New `FollowWriteRepositoryTest` (3) checks the SQL: decrements contain `GREATEST(..., 0)`, increments are plain `x = x + 1` updates, insert has `ON CONFLICT DO NOTHING`.

### Verified by hand (docker compose + `app-0.0.1-SNAPSHOT-exec.jar`, curl)
- As `bob`: `DELETE /v1/users/{caraId}/follow` returned `200 {"following":false}`; row `(bob, cara)` gone; `cara.follower_count` 1 to 0 and `bob.following_count` 2 to 1. Repeating it returned `200` with unchanged counters. Unfollowing `eve` (never followed) returned `200` and changed nothing.
- A follow followed by an unfollow of cara returned both counters to the values before the follow.
- Cache: after a `GET` of cara's profile (key `user:{cara}` present, `isFollowedByMe: true`), the unfollow removed both `user:{cara}` and `user:{bob}`; the next `GET` showed `followerCount` 0 and `isFollowedByMe: false`.
- Self `400`, unknown id `404`, malformed id `400`, no token `401`, all problem+json.
- `eve` followed ann (followers 4 to 5), then 10 parallel `DELETE`s: all `200`, ann back to 4, eve's following 0, no rows left.
- Floor: with both counters forced to 0 while the row existed, the unfollow left them at 0 (never negative).
- `mvn clean verify`: 58 unit tests in `users` (plus `common`) and the existing ITs pass. Seed data was restored afterwards (6 follows, original counters, Redis flushed).
