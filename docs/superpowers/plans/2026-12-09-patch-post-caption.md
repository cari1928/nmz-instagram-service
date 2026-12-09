# PATCH /v1/posts/{postId} (caption) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The author of a post can change its caption with `PATCH /v1/posts/{postId}`, answered with `204`.

**Architecture:** One atomic `UPDATE` through `JdbcClient` (new `PostWriteRepository`, same style as `FollowWriteRepository` in ticket 2-1), checks and error mapping in `PostServiceImpl`, then `PostCache.evict` after the update. A new `ForbiddenException` gives the service layer a way to answer 403.

**Tech Stack:** Java, Spring Boot (MVC, `JdbcClient`), Postgres, Redis, JUnit 5 + Mockito + AssertJ, Testcontainers ITs in `it`.

**Spec:** `docs/superpowers/specs/2026-12-09-patch-post-caption-design.md` · Ticket: `epics/epic4/ticket-4-5.md`

## Global Constraints

- Caption is the only editable field and is mandatory in the body; empty string and whitespace-only are valid and stored as received.
- Max caption length 2200 (`PostServiceImpl.MAX_CAPTION`), measured with `String.length()` like create.
- Messages (exact): `"caption cannot be null"`, `"caption must be at most 2200 characters"`.
- Check order: body (400) → post lookup/visibility (404 / 403) → update.
- 404 for unknown, `DELETED`, or someone else's non-`PUBLISHED` post; 403 only for someone else's `PUBLISHED` post; the author may edit own non-`DELETED` post whatever its status.
- Success is `204` with no body. Errors are `application/problem+json`.
- Update is a single statement (`... WHERE id = :id AND author_id = :callerId AND status <> 'DELETED'`); no read-modify-write, no explicit locking.
- Evict `post:{id}` **after** the update, outside any transaction.
- Unit tests in feature modules use no Spring context/containers (`mvn test` starts none); integration tests live in `it`, extend `AbstractIT`, use `PostFlow`.
- Commit messages end with the line `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>`. Commit only when the user has said to.

## Review Focus

1. Post deleted between the lookup and the update → UPDATE touches 0 rows → must answer 404, not 204 (Task 2 unit test).
2. Caption of exactly 2200 chars with astral characters (emoji count as 2 in `String.length()`): 1100 emoji accepted, 1101 rejected, same as create (Task 3 IT).
3. Caption sent as a non-string (`{"caption": 5}`) or malformed JSON → must be a 400 problem+json, not a 500 (Task 3 IT).
4. Two concurrent edits plus reads: final stored caption is one of the sent values and a read after the `204`s never returns the pre-edit caption from a stale cache entry (Task 3 IT).
5. A hidden post (`PROCESSING`/`DELETED`) edited by a non-author must not be distinguishable from a nonexistent id (Task 2 unit + Task 3 IT, 404 in both cases).

---

### Task 1: `ForbiddenException` and its 403 mapping

**Files:**
- Create: `common/src/main/java/com/instagram/common/exception/ForbiddenException.java`
- Modify: `common/src/main/java/com/instagram/common/exception/GlobalExceptionHandler.java`
- Test: `common/src/test/java/com/instagram/common/exception/GlobalExceptionHandlerTest.java`

**Interfaces:**
- Produces: `public class ForbiddenException extends RuntimeException` with `ForbiddenException(String message)`; `GlobalExceptionHandler.handleForbidden(ForbiddenException, WebRequest): ResponseEntity<ProblemDetail>`.

- [ ] **Step 1: Write the failing test** `forbiddenMapsTo403` in `GlobalExceptionHandlerTest`, next to the other mappings: `assertProblem(handler.handleForbidden(new ForbiddenException("Nope"), request), HttpStatus.FORBIDDEN, "Nope");`
- [ ] **Step 2: Run** `mvn -pl common test -Dtest=GlobalExceptionHandlerTest` — Expected: compilation FAIL (`ForbiddenException` undefined).
- [ ] **Step 3: Implement** `ForbiddenException` (javadoc "Thrown when the caller may not do this (HTTP 403)", same shape as `ConflictException`) and `handleForbidden` in `GlobalExceptionHandler` (`@ExceptionHandler`, javadoc like its siblings, returns `problem(HttpStatus.FORBIDDEN, ex.getMessage(), request)`).
- [ ] **Step 4: Run** the same command — Expected: PASS.
- [ ] **Step 5: Commit** `feat: ForbiddenException mapped to 403`

---

### Task 2: Atomic update and `PostService.updateCaption`

**Files:**
- Create: `posts/src/main/java/com/instagram/posts/dto/UpdatePostRequest.java`
- Create: `posts/src/main/java/com/instagram/posts/dao/repository/PostWriteRepository.java`
- Modify: `posts/src/main/java/com/instagram/posts/service/PostService.java`
- Modify: `posts/src/main/java/com/instagram/posts/service/impl/PostServiceImpl.java` (new constructor parameter; keep `MAX_CAPTION`)
- Test: `posts/src/test/java/com/instagram/posts/service/impl/PostServiceImplTest.java` (add a mock `PostWriteRepository writes` and pass it in `setUp`'s constructor call)

**Interfaces:**
- Consumes: `NotFoundException`, `BadRequestException`, `ForbiddenException` (Task 1), `PostRepository.findById`, `PostCache.evict(UUID)`.
- Produces:
  - `public record UpdatePostRequest(String caption)` (no bean-validation annotations; checks live in the service)
  - `PostWriteRepository` (`@Repository`, `JdbcClient`): `int updateCaption(UUID postId, UUID authorId, String caption)` running the single UPDATE from Global Constraints; returns the row count.
  - `PostService.updateCaption(UUID callerId, UUID postId, UpdatePostRequest request): void` with javadoc listing the 400/403/404 cases.

- [ ] **Step 1: Write the failing tests** in `PostServiceImplTest` (build the `Post` with the existing constructor; stub `posts.findById`, `writes.updateCaption`):
  - `updateCaptionRejectsNullRequestAndNullCaption`: `request == null` and `new UpdatePostRequest(null)` → `BadRequestException` "caption cannot be null"; `verifyNoInteractions(posts, writes, cache)`.
  - `updateCaptionRejectsMoreThan2200CharsAndAcceptsExactly2200`: 2201 `"a"` → `BadRequestException` "caption must be at most 2200 characters"; 2200 → no exception.
  - `updateCaptionAcceptsEmptyAndBlankText`: `""` and `"   "` → `writes.updateCaption(postId, ann, <same string>)` called.
  - `updateCaptionUnknownPostIsNotFound`: `findById` empty → `NotFoundException`; `verifyNoInteractions(writes, cache)`.
  - `updateCaptionDeletedPostIsNotFoundEvenForItsAuthor`.
  - `updateCaptionByAnotherUserOnPublishedPostIsForbidden`: bob on ann's `PUBLISHED` post → `ForbiddenException`; `verifyNoInteractions(writes, cache)`.
  - `updateCaptionByAnotherUserOnHiddenPostIsNotFound`: bob on ann's `PROCESSING` post → `NotFoundException`.
  - `updateCaptionByAuthorUpdatesThenEvictsInThatOrder`: ann on own `PUBLISHED` post (also run once with `PROCESSING`) → `InOrder`: `writes.updateCaption(postId, ann, "new")` then `cache.evict(postId)`.
  - `updateCaptionWithZeroRowsUpdatedIsNotFoundAndDoesNotEvict`: `writes.updateCaption(...)` returns `0` → `NotFoundException`; `verify(cache, never()).evict(any())`.
- [ ] **Step 2: Run** `mvn -pl posts -am test -Dtest=PostServiceImplTest` — Expected: compilation FAIL.
- [ ] **Step 3: Implement** the record, `PostWriteRepository.updateCaption` (`jdbc.sql(...).param(...).update()`), the `PostService` method, and `PostServiceImpl.updateCaption` in the order: validate (null request or null caption, then length) → `posts.findById(postId)` (404 if empty or `DELETED`) → if not author: `ForbiddenException` when status is `PUBLISHED`, else `NotFoundException` → `writes.updateCaption` (0 rows → `NotFoundException`) → `cache.evict(postId)`. No `@Transactional` and no `TransactionTemplate`: the single statement commits on its own, so the eviction is after the commit. Error messages: use the exact strings from Global Constraints; 404 text `"Post " + postId + " does not exist"` as in `get`.
- [ ] **Step 4: Run** the same command — Expected: all tests in `PostServiceImplTest` PASS (existing ones still green after the constructor change).
- [ ] **Step 5: Commit** `feat: update post caption in the service`

---

### Task 3: Controller and integration tests

**Files:**
- Modify: `posts/src/main/java/com/instagram/posts/controller/PostController.java`
- Modify: `it/src/test/java/com/instagram/it/PostFlow.java`
- Create: `it/src/test/java/com/instagram/it/PostUpdateIT.java`

**Interfaces:**
- Consumes: `PostService.updateCaption`, `UpdatePostRequest` (Task 2); `AuthHelper.patch(String path, String json, String token): ResponseSpec` (exists).
- Produces: `PostController.updateCaption(@AuthenticationPrincipal AuthenticatedUser caller, @PathVariable UUID postId, @RequestBody(required = false) UpdatePostRequest request): ResponseEntity<Void>` mapped `@PatchMapping("/v1/posts/{postId}")`, returns `ResponseEntity.noContent().build()`; `PostFlow.updateCaption(String postId, String rawJson): ResponseSpec` (PATCH as this user, raw body so bad JSON can be sent).

- [ ] **Step 1: Write the failing ITs** in `PostUpdateIT extends AbstractIT` (ann/bob via `PostFlow`, SQL via `jdbc`, cache via `redis`, as `PostReadIT` does). Add `PostFlow.updateCaption` first so the class compiles; tests:
  - `authorUpdatesCaptionAndEveryReadShowsIt`: ann creates post "before", reads it (cache key `post:{id}` now exists), PATCH `{"caption":"after"}` → `204` with empty body; `redis.hasKey("post:"+id)` is false; `GET` shows `after`; `GET /v1/users/{ann}/posts` item shows `after`.
  - `followerFeedShowsTheNewCaption`: bob follows ann (`follows` helper), wait for the fan-out as `FeedCacheIT` does, bob reads his feed once (caches the post), ann PATCHes, bob's feed shows the new caption. Copy the waiting/feed-reading approach from `FeedCacheIT` rather than inventing one.
  - `emptyStringIsAccepted`: PATCH `{"caption":""}` → `204`, `GET` caption is `""`.
  - `captionLengthLimit`: 2200 `a` → `204`; 2201 → `400`; 1100 emoji (`"😀".repeat(1100)`) → `204`; 1101 → `400`.
  - `nullMissingAndNonStringCaptionAreBadRequests`: `{"caption":null}`, `{}`, `{"caption":5}`, no body, and `{bad json` → `400` problem+json each (`content-type` `application/problem+json`); the `null`/`{}`/no-body ones carry detail "caption cannot be null". A malformed `postId` → `400`.
  - `unauthenticatedIsRejected`: no token → `401`.
  - `onlyTheAuthorCanEditAPublishedPost`: bob PATCH ann's post → `403`; caption in Postgres unchanged.
  - `hiddenAndMissingPostsAreNotFound`: unknown random UUID, a `DELETED` post (SQL; also as author), and ann's `PROCESSING` post as bob → `404` each; ann on her own `PROCESSING` post → `204`. Clear `post:{id}` keys after the SQL status changes, as `PostReadIT` does.
  - `concurrentEditsApplyOneAfterTheOther`: 10 threads released together by a latch (pattern from `PostCreateIT`), captions `c0..c9` → all `204`; stored caption is one of them and a following `GET` returns that same value.
- [ ] **Step 2: Run** `mvn -pl it -am verify -Dit.test=PostUpdateIT` (Docker running) — Expected: FAIL (405/404 on PATCH, or compilation if the helper is missing).
- [ ] **Step 3: Implement** `PostController.updateCaption` with javadoc (params, `204`, error cases) in the style of the existing methods.
- [ ] **Step 4: Run** the same command — Expected: all `PostUpdateIT` tests PASS. Run it 3 times in a row to check it is repeatable.
- [ ] **Step 5: Run** `mvn verify` from `instagram-service/` — Expected: whole build green, and `mvn test` alone still starts no containers.
- [ ] **Step 6: Commit** `feat: PATCH /v1/posts/{postId} to edit the caption`

---

### Task 4: Docs and status

**Files:**
- Modify: `endpoints.md`
- Modify: `epics/epic4/ticket-4-5.md`, `epics/epic4/epic-4.md`, `epics.md`

- [ ] **Step 1: Document** in `endpoints.md`: add `PATCH /v1/posts/{postId}` to the index and to Phase 2 after `GET /v1/posts/{postId}`: request `{ "caption": "New text" }`, response `204` no payload, a sentence that **caption is the only editable field today** and is mandatory, and the error table from the ticket (400, 401, 403, 404).
- [ ] **Step 2: Fix the ticket** `ticket-4-5.md` module layout line `posts/dao/repository/PostRepository` → `posts/dao/repository/PostWriteRepository  new (JdbcClient, atomic UPDATE; same style as FollowWriteRepository)`.
- [ ] **Step 3: Status:** set `ticket-4-5` to `DONE` in `epic-4.md`, E4 back to `DONE` in `epic-4.md` and the epic map in `epics.md`, once Task 3 is green.
- [ ] **Step 4: Commit** `docs: PATCH post caption endpoint and ticket status`

---

## Self-review notes
- Spec coverage: contract table (Tasks 2, 3), `ForbiddenException` (1), atomic UPDATE (2), evict after commit (2), tests (2, 3), `endpoints.md` note (4). Next-steps cache race stays out of scope by design.
- Deviation from the ticket's layout: `PostWriteRepository` instead of `PostRepository` (matches the JdbcClient pattern the repo already uses for writes); Task 4 fixes the ticket text.
- Types: `UpdatePostRequest`, `PostWriteRepository.updateCaption(UUID, UUID, String): int`, `PostService.updateCaption(UUID, UUID, UpdatePostRequest): void`, `PostFlow.updateCaption(String, String)` are used with the same names in every task.
