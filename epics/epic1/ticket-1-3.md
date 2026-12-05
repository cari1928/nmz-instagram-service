# ticket-1-3 Users and auth ITs

**Epic:** E1 Users · **Depends on:** [ticket-1-2](ticket-1-2.md), [ticket-0-4](../epic0/ticket-0-4.md) (IT base) · **Next:** E2 Follows

## Goal
Integration tests in the `it` module that exercise register, login, token security, profiles and the profile cache against the real app, Postgres and Redis. This is the last ticket of E1.

## Scope
All tests extend `AbstractIT` (ticket-0-4), run with the `dev` seed, and call `TestDataReset` after each test so they stay independent.

### Helper added here
- `AuthHelper`: `login(SeedUsers.ANN)` calls `POST /v1/auth/login` and returns the token; `bearer(token)` adds the header. Used by every later IT ticket.

### `AuthIT` (register, login, token security)
- Register a new user: `201`; the row in Postgres has lowercase username/email, a bcrypt hash, counters 0.
- The registered user can then log in with the password they chose.
- Same username again → `409`; same email again → `409`; username differing only by case (`Ann` vs `ann`) → `409`.
- Invalid body (bad username, bad email, 7-character password) → `400` with the `errors` list; malformed JSON → `400`.
- Login as a seed user (`ann@example.com` / `password123`) → `200`; the token's `sub` is ann's id and `exp` is about 1 h ahead.
- Wrong password and unknown email return identical `401` bodies.
- Security layer:
  - protected endpoint without a token → `401`, content type `application/problem+json`;
  - garbage token → `401`; token with a modified payload (bad signature) → `401`;
  - expired token (signed with the app's secret and a past `exp`, built in the test) → `401`;
  - valid token passes the security layer;
  - `GET /actuator/health` works without a token.

### `UserProfileIT` (profiles)
- `GET /v1/users/me` as ann: `email` present, `followerCount` 4, `followingCount` 1 (seed values), `avatarUrl` null.
- `PATCH /v1/users/me`: sending only `bio` changes only `bio` in Postgres; sending `""` clears a field; `null` leaves it unchanged; 101-character `fullName` → `400`; unknown fields such as `avatarMediaId` are ignored.
- `GET /v1/users/{id}`: public profile has no `email`; `isFollowedByMe` is `true` for ann → bob and `false` for ann → cara; unknown id → `404`; malformed id → `400`; no token → `401`.

### `UserProfileCacheIT` (cache-aside)
- First `GET /v1/users/{bobId}` creates Redis key `user:{bobId}` with a TTL between 1 and 600 s.
- A change made directly in Postgres (test JDBC) is **not** visible on the next `GET` (served from cache), and becomes visible after the key is deleted.
- `PATCH` as bob deletes `user:{bobId}`; the next `GET` shows the new value.
- `GET /v1/users/me` is always fresh: it reflects a direct Postgres change immediately.
- `isFollowedByMe` is computed per viewer even when the profile is cached: bob (follows ann) sees `true` and eve (does not) sees `false` for the same cached profile of ann. (bob and cara would not work here: both follow ann in the seed.)

Not covered here: Redis outage fallback (the Redis container is shared across tests, so it is covered by the unit test and the manual check in ticket-1-2).

## Out of scope
- Follow / unfollow ITs (ticket-2-4) and any feature from other epics.
- Load or performance testing.

## Tasks
1. `AuthHelper` and any request helpers the three test classes share.
2. `AuthIT` with the cases above (token tampering and expiry built in the test).
3. `UserProfileIT`.
4. `UserProfileCacheIT` with direct Redis and JDBC access for setup and assertions.
5. Verify the tests are order-independent (run twice, and in shuffled order).

## Acceptance criteria
- `mvn verify` from `instagram-service/` passes with Docker running; all new ITs are green.
- Running the IT suite twice in a row gives the same result, and the database is back to the seed state afterwards (6 users, 6 follows, Redis empty).
- Test classes pass in any order (Failsafe run-order randomised once, by hand).
- No test relies on data created by another test.
- `mvn test` still starts no containers.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- When this ticket is `DONE`, E1 is `DONE`: update the status in [epic-1.md](epic-1.md) and in the epic map in [epics.md](../../epics.md#epic-map).

## Implementation notes
- **Helpers:** `AuthHelper` (created per test in `AbstractIT`) wraps login, `bearer(token)`, JSON `post`/`patch`/`get` calls (token optional), and builds an expired token (signed with the app's secret) and a tampered one (payload swapped, original signature kept). `AbstractIT` now also exposes `jdbc` and `redis`, and calls `TestDataReset` in an `@AfterEach` for every IT, so individual tests do not have to. `SeedUser` got an `email()` helper (`<username>@example.com`).
- **Test counts:** `AuthIT` 11, `UserProfileIT` 7, `UserProfileCacheIT` 5 (plus the 7 of `AppBootsIT`).
- **Deviation from the ticket text:** for "the follow flag is computed per viewer even when the profile is cached" the ticket names bob and cara viewing ann, but both follow ann in the seed, so they would see the same value. The test uses bob (follows ann, `true`) and eve (does not, `false`) viewing ann's cached profile.
- **Seed users for logins:** all seed users share `password123`, so `AuthHelper.login(SeedUsers.X)` works for every seed user.

### Verified by hand
- `mvn clean verify` with Docker running and the compose stack stopped: 30 ITs plus the 41 unit tests pass.
- Order independence: ran the whole suite three times with `-Dfailsafe.runOrder=random` and random method order; class order differed between runs and all runs were green.
- Final state: a temporary `*IT` that asserts 6 users, 6 follows, no media/posts, untouched seed names/bios and an empty Redis passed both when it ran first and when it ran last (after the other ITs), so the suite leaves the seed state behind. The temporary class was deleted afterwards.
- `mvn test` starts no containers (container count unchanged).

## Things to be aware of
- **Redis outage fallback is not covered by an IT:** the Redis container is shared across tests, so it is covered by the unit tests and the manual check in ticket-1-2.
- **Deviation from the test list:** the per-viewer `isFollowedByMe` test uses bob (follows ann) and eve (does not), because bob and cara both follow ann in the seed and would see the same value.
- **Expired and tampered tokens are built in the test** with the app's own secret from configuration, so the test follows the app if the secret changes.
- **`TestDataReset` runs after every IT** (from `AbstractIT`), so tests do not clean up themselves; any new IT data must be covered by the reset.
- **Order independence is checked by hand,** with `-Dfailsafe.runOrder=random`; the build does not randomize the order by default.
