# ticket-4-3 List user's posts

**Epic:** E4 Posts · **Depends on:** [ticket-4-1](ticket-4-1.md) (posts exist; `PostCache`, `AuthorSummary`), [ticket-2-3](../epic2/ticket-2-3.md) (`PageCursor` in `common`) · **Next:** ticket-4-4 Posts and outbox ITs

## Goal
An authenticated user can page through a user's published posts, newest first. This is a helper endpoint for profile pages and for tests; it reads straight from Postgres and does not involve the feed or fan-out.

## Scope
### Endpoint
As in [endpoints.md](../../endpoints.md#get-v1usersuseridpostscursorlimit20) and the [list sequence diagram](../../design.md#list-a-users-posts-get-v1usersuseridposts). Not part of the original requirements.

| Method | Path | Success | Errors (problem+json) |
|--------|------|---------|-----------------------|
| GET | `/v1/users/{userId}/posts?cursor=&limit=20` | `200` `{ items: [...], nextCursor }` | `400` malformed id, invalid cursor or `limit` below 1, `401`, `404` unknown user |

- Each item: `postId`, `author { id, username, avatarUrl }`, `media`, `caption`, `createdAt` (same shape as the feed items; no `status`, since every item is `PUBLISHED`). `avatarUrl` is `null`; `media` has the single `1080` URL of the small version.
- Only `PUBLISHED` posts are returned: `PROCESSING` and `DELETED` posts never appear, not even to their author.
- Order: newest first. `limit` defaults to 20 and is capped at 50 (decision #16); `limit` below 1 → `400`.
- `nextCursor` is `null` on the last page. Cursor: opaque Base64 of `epochMs:postId` (decision #13), built and parsed with `PageCursor` from `common`. An undecodable cursor → `400`.
- Any authenticated user can read any user's posts (no private accounts).

### Query (`JdbcClient`, keyset pagination)
- `SELECT ... FROM posts WHERE author_id = :userId AND status = 'PUBLISHED'` plus the keyset condition, ordered by `(date_trunc('milliseconds', created_at), id)` descending, `LIMIT :limit + 1`.
- The keyset compares at millisecond precision, the same as the cursor, and ties are broken by post id. The extra row tells whether there is a next page; the cursor is built from the last row returned.

### Hydration
- **Author:** one lookup of the profile owner through `findAuthor` from `users` (cache-aside `user:{id}`), reused for every item. It also gives the `404` for an unknown user, checked before the posts query.
- **Media URLs:** one batched lookup of the rendition keys for the page's `media_id`s through `media`, then URLs built with the media URL builder. If ticket-3-1's `MediaService` has no batch method, add a read-only one there (no new behavior). Modules never join each other's tables.
- The list neither reads nor writes `post:{id}`; it stays consistent with Postgres, and `PostCache` is used by `GET /v1/posts/{id}` and by the feed.

### Module layout (in `posts`)
```
posts/
  controller/PostController              (GET /v1/users/{userId}/posts added)
  service/PostService, impl/PostServiceImpl     (listByAuthor)
  dao/repository/PostQueryRepository     (JdbcClient: keyset page)
  dto/PostListResponse, PostListItem
```

## Out of scope
- Feeds and fan-out (E5, E6), likes or comment counts, filtering by date.
- Listing the caller's own unpublished posts.
- A delete-post endpoint (a `DELETED` post can only be produced by SQL for now).
- Integration tests (ticket-4-4).

## Tasks
1. `PostQueryRepository` with the keyset query.
2. `PostServiceImpl.listByAuthor`: user check, limit rules, `limit + 1`, cursor, author and media hydration.
3. `GET` mapping, `PostListResponse` / `PostListItem`.
4. Batch rendition lookup in `media` if it is not there yet.
5. Unit tests (below).

## Unit tests (module only, no Spring context, no infra)
- Default limit 20; limit above 50 capped to 50; limit 0 or negative → bad request; invalid cursor → bad request.
- Unknown user → not found, without querying the posts.
- Paging: with `limit + 1` rows the extra row is dropped and `nextCursor` encodes the last returned row; with `limit` or fewer rows `nextCursor` is `null`; empty result → empty items and `null` cursor.
- The decoded cursor reaches the repository as the keyset position.
- Hydration: the author is fetched once for the whole page; media URLs come from a single batched media lookup and the URL builder; a post whose media has no rendition gets an empty `media` map instead of failing.
- (SQL, ordering and keyset behavior are exercised in ticket-4-4.)

## Acceptance criteria
Checked by hand with curl (docker compose + `app`), logged in as `bob`, with three posts created by `ann` through the ticket-4-1 flow:
- `GET /v1/users/{annId}/posts` returns the three posts, newest first, each with author `ann`, `avatarUrl: null`, a `1080` media URL that downloads a valid image, caption and `createdAt`, and `nextCursor: null`.
- With `limit=1` the first page has one post and a `nextCursor`; following the cursors returns each post exactly once, newest to oldest, and the last page has `nextCursor: null`.
- A post created by `ann` between page 1 and page 2 does not duplicate or drop any post of the original set.
- `GET /v1/users/{eveId}/posts` (no posts) returns an empty `items` list and `nextCursor: null`.
- A post set to `DELETED` and another set to `PROCESSING` by SQL do not appear.
- `limit=500` returns at most 50 posts; `limit=0` → `400`; garbage `cursor` → `400`; unknown user → `404`; malformed id → `400`; no token → `401`; all problem+json.
- Unit tests pass with `mvn test`.

## Definition of done
- Meets the acceptance criteria and was checked by hand; test posts are removed afterwards.
- Unit tests in the module; the integration tests come in ticket-4-4.

## Things to be aware of
- **Millisecond cursors:** `created_at` has microsecond precision in Postgres, so the query truncates it to milliseconds to match the cursor, same as the follower lists in ticket-2-3. Two posts in the same millisecond are ordered by post id.
- **The sort expression cannot use the `(author_id, created_at DESC)` index for ordering,** because of the truncation. That is fine for the small version (one author's rows only); a large author would need the expression indexed or `created_at` stored at millisecond precision.
- **Own non-published posts are hidden too:** an author cannot list their `PROCESSING` posts here. In the small version posts are `PUBLISHED` from creation, so this only matters after the async media worker exists.
- **No cache on the list:** every profile-page view hits Postgres once for the posts, once for the media renditions, and the user cache for the author.
- **Unconfirmed names:** `findAuthor`, `PostCache` and the media lookup come from tickets 4-1 and 3-1; check the real signatures before coding, because the `posts` sources were still placeholders when this ticket was written.
- **`PageCursor` comes from ticket-2-3:** if that ticket is not merged yet, create it in `common` as described there and let ticket-2-3 reuse it.

## Deviations
- **`PageCursor` copied from `instagram-service`:** ticket-2-3 is not done in `instagram-service-2` yet, so `PageCursor` and its test were copied into `common/utilities` as described there. Ticket-2-3 should reuse it, not recreate it.
- **`PostController` has no class-level mapping:** the `/v1/posts` prefix was removed and each method has its full path, because the list route lives under `/v1/users/{userId}/posts`.
- **Batch media lookup added to `media`:** `MediaService.findAll(Collection<UUID>)` (read-only), as the ticket allowed.
- **New `PostRow` DTO:** the keyset query returns `PostRow` (id, media id, caption, created at) before hydration.
- **Not checked by hand yet:** the curl steps, including downloading a media URL from the list. A throwaway integration test (since deleted) covered the SQL ordering, paging with a post inserted between pages, same-millisecond ties, hidden `DELETED` / `PROCESSING` posts, and the 400/401/404 cases, using media rows inserted by SQL.
