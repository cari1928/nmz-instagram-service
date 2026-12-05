# ticket-1-2 Users CRUD

**Epic:** E1 Users · **Depends on:** [ticket-1-1](ticket-1-1.md) (auth), ticket-0-2 (Redis), ticket-0-3 (`users` and `follows` tables) · **Next:** [ticket-1-3 Users and auth ITs](ticket-1-3.md)

## Goal
An authenticated user can read their own profile, update it, and read any other user's public profile. Public profiles are served with Redis cache-aside.

## Scope
### Endpoints
As in [endpoints.md](../../endpoints.md#users). All require a token.

| Method | Path | Success | Errors (problem+json) |
|--------|------|---------|-----------------------|
| GET | `/v1/users/me` | `200` own profile (includes `email`) | `401` |
| PATCH | `/v1/users/me` | `200` same body as `GET /v1/users/me` | `400` validation, `401` |
| GET | `/v1/users/{userId}` | `200` public profile (no `email`) | `400` malformed id, `401`, `404` unknown user |

Response fields:
- `GET /v1/users/me`: `id`, `username`, `email`, `fullName`, `bio`, `avatarUrl`, `followerCount`, `followingCount`.
- `GET /v1/users/{userId}`: `id`, `username`, `fullName`, `bio`, `avatarUrl`, `followerCount`, `followingCount`, `isFollowedByMe`.
- `avatarUrl` is always `null` (avatars are not in the small version).

### Update rules (`PATCH /v1/users/me`)
- Editable fields: `fullName` (max 100) and `bio` (max 150). Nothing else: no username, email or password change.
- Partial update: an omitted or `null` field is left unchanged; an empty string clears it.
- Unknown fields (e.g. `avatarMediaId`) are ignored.
- Over-length values → `400` with the `errors` list (same format as ticket-1-1).

### Cache-aside (Redis `user:{userId}`)
- `GET /v1/users/{userId}`: read the `user:{id}` HASH; on a miss, read Postgres and store the public profile fields with a **10-minute TTL**.
- `PATCH /v1/users/me`: update Postgres first, then **delete** `user:{id}`.
- `GET /v1/users/me` reads Postgres directly (always fresh, includes `email`, which is never cached).
- `isFollowedByMe` is per viewer, so it is **not** cached: one `exists` query on `follows` per request.
- A Redis failure must not fail the request: log it and fall back to Postgres.
- `UserProfileCache` (get / put / evict) is a public helper inside `users`, because the follow tickets (E2) must evict `user:{followerId}` and `user:{followeeId}` when counters change.

### Module layout
```
users/
  controller/UserController
  service/UserService, impl/UserServiceImpl
  service/helpers/UserProfileCache, UserMapper
  dao/entity/Follow (minimal, read-only for now), dao/repository/FollowRepository (exists query)
  dao/repository/UserRepository (additions)
  dto/UserMeResponse, UserProfileResponse, UpdateProfileRequest
```
- The caller comes from `@AuthenticationPrincipal AuthenticatedUser` (ticket-1-1).
- The `Follow` entity here only supports the `isFollowedByMe` check; ticket-2-1 extends it with writes.

## Out of scope
- Avatars (dropped from the small version).
- Changing username, email or password; deleting a user; searching users.
- Followers / following lists and follow / unfollow (E2).
- Integration tests (ticket-1-3).

## Tasks
1. `UserService` and `UserServiceImpl`: `getMe`, `getProfile(viewerId, userId)`, `updateMe`.
2. `UserProfileCache` over `StringRedisTemplate` (HASH fields, TTL 10 min, errors swallowed and logged).
3. `Follow` entity and `FollowRepository.exists…(followerId, followeeId)`.
4. DTOs with validation, `UserMapper`, `UserController`.
5. Unit tests (below).

## Unit tests (module only, no Spring context, no infra)
- `getMe`: returns own data including `email`; unknown caller id → not found.
- `getProfile`: cache hit returns without calling the repository; cache miss reads the repository and stores in cache; unknown user → not found; `isFollowedByMe` true and false from the follow repository; `email` never in the public response.
- Cache failure (the cache helper throws): the profile is still returned from the repository.
- `updateMe`: only `fullName` changes when only it is sent; `null` leaves a field unchanged; empty string clears; the cache entry is evicted after the update; over-length values rejected.
- `UserMapper`: `avatarUrl` is `null`.

## Acceptance criteria
Checked by hand with curl (docker compose + `app`), logged in as `ann`:
- `GET /v1/users/me` returns her data with `email`, `followerCount` 4 and `followingCount` 1.
- `PATCH /v1/users/me` with `{ "bio": "hello" }` returns the updated profile; `fullName` is unchanged; the row in Postgres is updated.
- `GET /v1/users/{bobId}` shows `isFollowedByMe: true` (ann follows bob) and no `email`; `GET /v1/users/{eveId}` shows `false`.
- After the first `GET /v1/users/{bobId}`, key `user:{bobId}` exists in Redis with a TTL of at most 600 s; after `PATCH` as bob, `user:{bobId}` is gone.
- Unknown id → `404` problem+json; malformed id → `400`; no token → `401`.
- `fullName` of 101 characters → `400` with an `errors` list.
- With Redis stopped, `GET /v1/users/{bobId}` still returns `200`.
- Unit tests pass with `mvn test`.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- Unit tests in the module; the integration tests come in ticket-1-3.

## Implementation notes
- **Dependencies:** `users` gets `spring-security-core` (for `@AuthenticationPrincipal`) and `spring-data-redis` (for `StringRedisTemplate`).
- **Cache helper vs. Redis failures:** `UserProfileCache` swallows and logs Redis errors itself (a failing Redis looks like a miss and writes/evicts do nothing), as in task 2. So the service has no extra try/catch, and "cache failure still returns the profile" is covered by the cache helper tests (throwing Redis template) plus a service test where the cache behaves like a miss.
- **Cached fields:** the HASH holds `username`, `fullName`, `bio`, `followerCount`, `followingCount`; null `fullName`/`bio` are not written (a HASH cannot hold null) and read back as null. `email` and `isFollowedByMe` are never cached.
- **`updateMe` is deliberately not `@Transactional`:** the row is committed by `save` before the cache entry is evicted, so a concurrent reader cannot re-cache the old values after the eviction.
- **Clearing a field:** an empty string stores `null` (the response then shows `null`).
- **`isFollowedByMe`:** `FollowRepository.existsById(new FollowId(viewer, user))` with a minimal read-only `Follow` entity and an embeddable `FollowId`.
- **Malformed id:** the framework's type-mismatch handling already returns `400` problem+json, no extra code.
- Counters shown are the denormalized columns; ticket-2-1/2-2 must call `UserProfileCache.evict` for both users when they change.

### Verified by hand (docker compose + `app-0.0.1-SNAPSHOT-exec.jar`, curl, as `ann`)
- `GET /v1/users/me`: `200` with `email`, `followerCount` 4, `followingCount` 1.
- `PATCH /v1/users/me` with `{"bio":"hello","avatarMediaId":"x"}`: `200`, `bio` updated, `fullName` unchanged, `avatarMediaId` ignored; Postgres row updated.
- `GET /v1/users/{bobId}`: `isFollowedByMe: true`, no `email`; `GET /v1/users/{eveId}`: `false`.
- After the first `GET` of bob, `user:{bobId}` exists in Redis with TTL 600 s and the expected hash; after `PATCH` as bob the key is gone.
- Unknown id `404` and malformed id `400` (both problem+json); no token `401`; 101-char `fullName` `400` with an `errors` list.
- With the Redis container stopped, `GET /v1/users/{bobId}` still returned `200`.
- `mvn clean verify`: 41 unit tests (common 6, users 35) and `AppBootsIT` pass. Seed data (ann's bio, bob's name) was restored afterwards.

## Things to be aware of
- **Cached counters can be stale:** `user:{id}` holds `followerCount` / `followingCount` for up to 10 minutes unless the follow tickets evict it, which they must do for both users.
- **A Redis outage looks like a cache miss:** the helper swallows and logs errors, so requests still succeed from Postgres.
- **`updateMe` is deliberately not `@Transactional`:** the row is committed before the cache entry is evicted, so a concurrent reader cannot re-cache the old values.
- **Clearing a field stores `null`:** an empty string becomes `null`, and `null` values are not written to the Redis HASH.
- **`avatarUrl` is always `null`** (avatars are out of the small version), and unknown request fields such as `avatarMediaId` are silently ignored.
- **The `Follow` entity here is minimal and read-only;** ticket-2-1 owns the writes.
