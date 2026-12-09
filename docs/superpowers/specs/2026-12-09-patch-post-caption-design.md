# PATCH /v1/posts/{postId} (caption) – short design

## Intent
Let an author edit the caption of their own post. Caption is the only editable field for now; the endpoint is a PATCH so more fields can be added later without a contract change. The FE refreshes its view after the call, so no payload is returned.

## Goals
- Author can change the caption; the change shows in `GET /v1/posts/{id}` and the feed.
- Concurrent edits apply sequentially.
- Documented in `endpoints.md`, including "caption is the only editable field today".

## Non-goals
- Other fields (media, status), or a general partial-update mechanism.
- Edit history / audit, optimistic locking, or an "edited" marker.
- Closing the cache race (see Next steps).

## Contract
Request `{ "caption": "..." }`. Caption is mandatory in the body; an empty string is valid (the column is nullable varchar(2200)).

| Case | Response (problem+json for errors) |
|------|------------------------------------|
| Updated | `204`, no body |
| No/invalid token | `401` (existing security filter) |
| `caption` null or missing, or no body | `400` "caption cannot be null" |
| `caption` > 2200 chars | `400` "caption must be at most 2200 characters" (same wording as create) |
| Post does not exist, or is `DELETED` | `404` |
| Caller is not the author, post is not `PUBLISHED` | `404` (same as `GET`, does not reveal hidden posts) |
| Caller is not the author, post is `PUBLISHED` | `403` |

## Design
- New `ForbiddenException` in `common` + handler in `GlobalExceptionHandler` (403 problem+json). Repo had no way to throw 403 from a service.
- Controller `PATCH /v1/posts/{postId}` with `@AuthenticationPrincipal`; new `PostService.updateCaption(callerId, postId, request)`.
- Request DTO `UpdatePostRequest(String caption)`. Null and length checks are done in the service so the messages match the ones above (bean validation would return the generic "Validation failed" body).
- Order: validate body (400) → load post (404 / 403 rules) → update.
- Update is one atomic statement: `UPDATE posts SET caption = ? WHERE id = ? AND author_id = ? AND status <> 'DELETED'`. Row locking in Postgres serializes concurrent edits; last write wins. No read-modify-write.
- After the update, `PostCache.evict(postId)` (existing helper). The feed hydrates from the same `post:{id}` key, so one eviction covers both. Eviction runs outside any transaction, after the commit (pattern from ticket 2-1).

## Approaches considered
1. **Atomic UPDATE + evict after commit** (chosen): simplest, matches the 20-minute scope and repo patterns.
2. Load entity, mutate, save (JPA): read-modify-write, needs `@Version` or a lock to be sequential; more code for no gain.
3. Write-through (update the cache entry instead of evicting): avoids a cache miss but adds the same race and more code.

## Tests
- Unit (`posts`): service paths for 400 / 403 / 404 / success + eviction call.
- Integration (`it`): 401, 400 (null, too long), 403, 404 (unknown, deleted, other's hidden post), 204 then `GET` shows the new caption and the feed hydrates it, empty string accepted, two concurrent PATCHes end with one of the two values.

## Next steps (separate effort)
Cache race: a reader that loaded the old row before the commit can re-cache the old caption after our eviction, until the 10 min TTL expires. Options then: evict again after a short delay, or version the cached value.

## Left to the builder
Exact class/method names, test fixtures, and the ticket id/epic placement.
