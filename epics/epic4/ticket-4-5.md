# ticket-4-5 PATCH post caption

**Epic:** E4 Posts · **Depends on:** [ticket-4-1](ticket-4-1.md) (`PostService`, `PostCache`, `GET /v1/posts/{id}`), [ticket-4-4](ticket-4-4.md) (`PostFlow`, IT base) · **Design:** [2026-12-09-patch-post-caption-design.md](../../docs/superpowers/specs/2026-12-09-patch-post-caption-design.md)

## Goal
The author of a post can change its caption. Caption is the only editable field for now; the endpoint is a `PATCH` so other fields can be added later without changing the contract.

## Scope
### Endpoint
Add it to [endpoints.md](../../endpoints.md) (Phase 2, next to `GET /v1/posts/{postId}`), saying clearly that **caption is the only editable field today** and that it is mandatory in the body.

| Method | Path | Success | Errors (problem+json) |
|--------|------|---------|-----------------------|
| PATCH | `/v1/posts/{postId}` | `204`, no body | `400` caption null, missing or over 2200 chars, or malformed id; `401`; `403` caller is not the author of a `PUBLISHED` post; `404` post unknown, `DELETED`, or not `PUBLISHED` and not the caller's |

Request
```json
{ "caption": "New text" }
```

### Behavior
- Order of checks: body (`400`) → post lookup and visibility (`404` / `403`) → update.
- `caption` null, missing, or no body → `400` "caption cannot be null". Longer than 2200 characters → `400` "caption must be at most 2200 characters" (same wording as create). An empty string and whitespace-only text are valid and stored as received. Unknown extra fields are ignored.
- Ownership: the author's post → update. Someone else's `PUBLISHED` post → `403`. Someone else's non-`PUBLISHED` post → `404` (same as `GET`, so a hidden post is not revealed). `DELETED` or unknown → `404`. The author may edit their own non-`DELETED` post whatever its status.
- Sending the same caption again is not special: `204`, and the cache is evicted again.

### Update and concurrency
- One atomic statement, no read-modify-write: `UPDATE posts SET caption = :caption WHERE id = :id AND author_id = :callerId AND status <> 'DELETED'`. Postgres row locks make concurrent edits run one after the other; the last one wins.
- The row count is the safety net: `0` rows (the post changed or was deleted after the check) → `404`.

### Cache
- After the update commits, `PostCache.evict(postId)`, outside any transaction (same reasoning as ticket-2-1: evicting before the commit lets a concurrent reader re-cache the old value).
- The feed hydrates posts through the same `post:{id}` key (`findByIds`), so this one eviction covers `GET /v1/posts/{id}` and the feed. `GET /v1/users/{id}/posts` reads Postgres directly and needs nothing.
- Known gap, **out of scope**: a reader that loaded the old row before the commit can re-cache the old caption after the eviction, until the 10 minute TTL expires (see Next steps).

### Module layout
```
common/exception/ForbiddenException              new, 403
common/exception/GlobalExceptionHandler          add handler -> problem+json
posts/controller/PostController                  add PATCH /v1/posts/{postId} -> 204
posts/service/PostService, impl/PostServiceImpl  add updateCaption(callerId, postId, request)
posts/dao/repository/PostRepository             add the atomic UPDATE (@Modifying query or JdbcClient, follow what 4-1/4-3 use)
posts/dto/UpdatePostRequest                      record UpdatePostRequest(String caption)
```
Null and length checks live in the service (not bean validation) so the messages match the ones above; bean validation would answer with the generic "Validation failed" body.

## Out of scope
- Other editable fields, edit history, an "edited" marker, optimistic locking.
- The cache race above, and write-through cache updates.
- FE changes (the FE only has to refresh its view after the `204`).

## Next steps (separate effort)
Close the cache race: evict again after a short delay, or version the cached value.

## Tasks
1. `ForbiddenException` + handler in `GlobalExceptionHandler` (and a case in `GlobalExceptionHandlerTest`).
2. `UpdatePostRequest`, repository update, `PostService.updateCaption`, controller method.
3. Unit tests in `PostServiceImplTest`: caption null, too long (2201) and exactly 2200, empty string, unknown post, `DELETED`, other's `PUBLISHED` → `ForbiddenException`, other's non-`PUBLISHED` → `NotFoundException`, author success evicts the cache once (and only after the update), `0` rows updated → `404`.
4. `PostUpdateIT` in the `it` module (extends `AbstractIT`, uses `PostFlow`):
   - `204` then `GET /v1/posts/{id}` shows the new caption, even when the post was cached before the edit; a feed read by a follower also shows it;
   - `GET /v1/users/{id}/posts` shows the new caption;
   - empty string accepted; 2200 accepted, 2201 → `400`; null, missing field and empty body → `400`; all errors are problem+json;
   - `401` without token; `403` for `bob` on ann's `PUBLISHED` post; `404` for an unknown id, a `DELETED` post (SQL), and ann's `PROCESSING` post as `bob`; `204` for ann on her own `PROCESSING` post; malformed id → `400`;
   - **Concurrency** (10 threads released together, different captions): all `204`, and the stored caption is exactly one of the ten sent.
5. Document the endpoint in `endpoints.md`.

## Acceptance criteria
- `mvn verify` from `instagram-service/` passes with Docker running; the new unit tests and `PostUpdateIT` are green, and the existing suites still pass.
- `mvn test` still starts no containers.
- Calls behave as in the table above; the caption change is visible on `GET /v1/posts/{id}`, the feed and the user's posts right after the `204`.
- Running `PostUpdateIT` several times in a row gives the same result.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- `endpoints.md` documents the endpoint and that caption is the only editable field.
- Status updated in [epic-4.md](epic-4.md) and in the epic map in [epics.md](../../epics.md#epic-map).
