# Epics & Tickets (BE)

## Epic map
Status: `TODO` · `IN PROGRESS` · `DONE`. Update here when an epic changes state; ticket-level status lives in each epic's own file.

| Epic | Name | Scope | Status |
|------|------|-------|--------|
| [E0](epics/epic0/epic-0.md) | Foundation | BE | DONE |
| [E1](epics/epic1/epic-1.md) | Users | BE | DONE |
| [E2](epics/epic2/epic-2.md) | Follows | BE | DONE |
| [E3](epics/epic3/epic-3.md) | Media | BE | DONE |
| [E4](epics/epic4/epic-4.md) | Posts | BE | IN PROGRESS |
| [E5](epics/epic5/epic-5.md) | Fan-out | BE | DONE |
| [E6](epics/epic6/epic-6.md) | Feed | BE | DONE |
| [E7](epics/epic7/epic-7.md) | FE Foundation | FE | DONE |
| [E8](epics/epic8/epic-8.md) | FE Users and Follows | FE | DONE |
| [E9](epics/epic9/epic-9.md) | FE Posts and Feed | FE | DONE |

## Open questions
Sorted by priority. "Proposed default" is what I'd do if there is no answer, so nothing blocks. Mark an item `RESOLVED` with the decision when answered.

### Resolved
| # | Question | Decision |
|---|----------|----------|
| 1 | Maven root location | BE lives in `instagram-service/` (Maven root), FE in `instagram-ui/`. Docs and `epics/` stay at the project root |
| 2 | Exact versions | Pin versions from the Spring Boot 4 BOM; check compatibility when creating the parent pom (ticket-0-1) |
| 3 | ID type | Random UUID (v4) |
| 4 | Error response format | RFC 7807 `application/problem+json` via a shared handler in `common` |
| 5 | Auth details | Access token only (1 h), no refresh token in the small version, auth inside `users`, JWT filter in `app`. Password rules: see #18 |
| 6 | Images without a CDN | Public-read bucket for renditions; API returns plain LocalStack S3 URLs (CDN is part of the large-scale plan) |
| 7 | Upload limits | JPEG/PNG only, 10 MB max, one 1080 px-wide JPEG rendition via the JDK's `ImageIO` |
| 8 | `likeCount` in feed | Removed from the feed response until likes exist |
| 9 | Delete post | Out of scope for now; `DELETED` status stays in the schema and the feed filter handles it |
| 10 | Posts by user endpoint; author's own feed | Endpoint included: `GET /v1/users/{id}/posts` as a profile and testing helper (BE ticket-4-3, FE ticket-9-3). Author **sees their own post** in their own feed: fan-out also writes to `feed:{authorId}` |
| 11 | Kafka details | 1 topic (`post-published`), 3 partitions, message key = `authorId`, 3 retries then log and skip (DLQ deferred) |
| 12 | Feed filter for unfollowed authors | One batched query per page: authors in the page ∩ the reader's follows |
| 13 | Feed cursor format | Opaque Base64 of `epochMs:postId` |
| 14 | Seed user password | `password123` for all seed users; bcrypt hash generated once and committed in the changelog |
| 15 | Cache TTLs | 10 minutes for `post:*` and `user:*` |
| 16 | Page sizes | Default 20, max 50 for lists and feed |
| 17 | FE tooling | No UI library: plain CSS, React state/context, only `react-router` |
| 19 | Local S3 store | LocalStack (S3 only) instead of MinIO, whose community images can no longer be pulled. LocalStack Community does not enforce bucket policies, so the `originals/` private / `renditions/` public split is defined but not verifiable locally. Accepted for the small version; real S3 enforces it |
| 20 | Avatars | Option A: dropped from the small version. `PATCH /v1/users/me` has no `avatarMediaId`, `avatarUrl` is always `null` (FE shows a placeholder), the `avatar_media_id` column stays unused. Upgrade path if wanted later: invert the module order to `common` ← `media` ← `users` |
| 18 | Password rules | Minimum 8 characters, no other rules; stored as bcrypt |

### High
None open.


### Medium
None open.

### Low
None open.

## Index
- [Open questions](#open-questions)
- [Definition of done](#definition-of-done)
- [E0 Foundation](#e0-foundation)
- [E1 Users](#e1-users)
- [E2 Follows](#e2-follows)
- [E3 Media](#e3-media)
- [E4 Posts](#e4-posts)
- [E5 Fan-out](#e5-fan-out)
- [E6 Feed](#e6-feed)
- [Suggested order](#suggested-order)
- [FE tickets](#epics--tickets-fe) (E7 to E9)

BE is the main scope. FE tickets are further down and are done only if time allows.

## Definition of done
Each ticket delivers one working functionality:
- Implemented in its module, following the [repo structure](design.md#repo-structure-small-version).
- Unit tests in the module (no Spring context, no infra).
- Manually verified against the running app (docker compose), e.g. with curl or an `.http` file.
- Integration tests live in the `it` module and are done in a dedicated **IT ticket, the last ticket of each epic**. Feature tickets themselves ship with unit tests only.
- Endpoints match [endpoints.md](endpoints.md); schema matches [data-model.md](data-model.md).

## E0 Foundation
| ID | Ticket | Delivers | Depends on |
|----|--------|----------|------------|
| ticket-0-1 | Maven multi-module skeleton | Modules `app`, `common`, `users`, `media`, `posts`, `fanout`, `feed`, `it`; Java 21 + Spring Boot 4; app boots | none |
| ticket-0-2 | Local infra | docker compose: Postgres, Kafka, Redis, LocalStack (S3); connection config in `app` | ticket-0-1 |
| ticket-0-3 | Initial schema + seed | Liquibase master changelog, per-module changelogs, 6 seed users + follows (`dev` context) | ticket-0-2 |
| ticket-0-4 | IT module setup | Testcontainers base class (Postgres, Kafka, Redis, LocalStack); smoke test: app boots, Liquibase runs, seed users present | ticket-0-3 |

## E1 Users
| ID | Ticket | Delivers | Depends on |
|----|--------|----------|------------|
| ticket-1-1 | Register and login | `POST /v1/auth/register`, `POST /v1/auth/login`, JWT issue + security filter in `app` | ticket-0-4 |
| ticket-1-2 | Users CRUD | `GET /v1/users/me`, `PATCH /v1/users/me`, `GET /v1/users/{id}`; Redis cache-aside for profiles | ticket-1-1 |
| ticket-1-3 | Users and auth ITs | register/login, profile read/update, profile cache-aside and invalidation | ticket-1-2 |

No delete-user endpoint in scope.

## E2 Follows
| ID | Ticket | Delivers | Depends on |
|----|--------|----------|------------|
| ticket-2-1 | POST follow | `POST /v1/users/{id}/follow`; idempotent, counters updated in one trx | ticket-1-2 |
| ticket-2-2 | DELETE follow | `DELETE /v1/users/{id}/follow`; idempotent, counters updated | ticket-2-1 |
| ticket-2-3 | List followers / following | `GET /v1/users/{id}/followers`, `.../following`; cursor pagination. Also the internal follower paging used by fan-out | ticket-2-1 |
| ticket-2-4 | Follows ITs | follow/unfollow idempotency, counters, self-follow and unknown-user errors, lists and paging | ticket-2-2, ticket-2-3 |

## E3 Media
| ID | Ticket | Delivers | Depends on |
|----|--------|----------|------------|
| ticket-3-1 | Upload media | `POST /v1/media/uploads`, pre-signed PUT to S3 (LocalStack), `POST .../complete` generates one rendition and sets `READY` | ticket-1-1 |
| ticket-3-2 | Media ITs | upload flow against LocalStack, rendition created, media `READY` | ticket-3-1 |

## E4 Posts
| ID | Ticket | Delivers | Depends on |
|----|--------|----------|------------|
| ticket-4-1 | POST post | `POST /v1/posts` + `GET /v1/posts/{id}`; idempotency key; post + outbox event in one trx | ticket-3-1 |
| ticket-4-2 | Outbox relay | Polls `outbox_events` (`FOR UPDATE SKIP LOCKED`), publishes `PostPublished` to Kafka, marks published | ticket-4-1 |
| ticket-4-3 | List user's posts | `GET /v1/users/{id}/posts`; `PUBLISHED` only, newest first, keyset pagination, author via cache-aside (helper for profiles and tests) | ticket-4-1 |
| ticket-4-4 | Posts and outbox ITs | create post, idempotency key, post + outbox row in one trx, relay publishes to Kafka without duplicates, list user's posts and paging | ticket-4-2, ticket-4-3 |
| ticket-4-5 | PATCH post caption | `PATCH /v1/posts/{id}` (caption only, author only, `204`); atomic UPDATE, evicts `post:{id}` after commit | ticket-4-1, ticket-4-4 |

## E5 Fan-out
| ID | Ticket | Delivers | Depends on |
|----|--------|----------|------------|
| ticket-5-1 | Fan-out consumer | Consumes `PostPublished`, pages followers, `ZADD feed:{id}` for each follower and for the author, trims to ~800 | ticket-4-2, ticket-2-3 |
| ticket-5-2 | Fan-out ITs | `PostPublished` lands in every follower's `feed:{id}`, trimming, redelivery is idempotent | ticket-5-1 |

## E6 Feed
| ID | Ticket | Delivers | Depends on |
|----|--------|----------|------------|
| ticket-6-1 | Read feed | `GET /v1/feed`; reads `feed:{id}`, hydrates (cache-aside), filters unfollowed authors, cursor pagination | ticket-5-1 |
| ticket-6-2 | Feed ITs | feed read, hydration, cache miss path, cursor pagination, unfollowed authors filtered | ticket-6-1, ticket-5-2 |
| ticket-6-3 | End-to-end scenario IT | ann uploads and posts → bob's feed contains it; eve's stays empty; unfollow hides it | ticket-6-2, ticket-2-4, ticket-3-2, ticket-4-4 |

## Suggested order
```
ticket-0-1 → ticket-0-2 → ticket-0-3 → ticket-0-4 → ticket-1-1 → ticket-1-2 → ticket-1-3 → ticket-2-1 → ticket-2-2 / ticket-2-3 → ticket-2-4
                                         └→ ticket-3-1 → ticket-3-2 → ticket-4-1 → ticket-4-2 / ticket-4-3 → ticket-4-4 → ticket-5-1 → ticket-5-2 → ticket-6-1 → ticket-6-2 → ticket-6-3
```
Each epic ends with its IT ticket. E2 and E3 are independent once E1 is done, so they can be swapped or interleaved.

---

# Epics & Tickets (FE)

Secondary scope: a simple UI to play with the endpoints and the end-to-end flow. React + TypeScript, lives in `instagram-ui/` at the project root (not a Maven module). Plain and functional, no design polish. FE tickets start only after their BE dependency is done.

## F-Index
- [E7 FE Foundation](#e7-fe-foundation)
- [E8 FE Users and Follows](#e8-fe-users-and-follows)
- [E9 FE Posts and Feed](#e9-fe-posts-and-feed)

Definition of done: the page works against the running BE (docker compose + app) and the flow can be tried by hand. No automated FE tests required.

## E7 FE Foundation
| ID | Ticket | Delivers | Depends on |
|----|--------|----------|------------|
| ticket-7-1 | FE skeleton | Vite + React + TypeScript in `instagram-ui/`, router, basic layout with nav (Feed, New post, Profile, Logout) | none |
| ticket-7-2 | API client and auth state | Typed fetch wrapper, base URL via dev proxy, JWT stored and sent as `Authorization: Bearer`, redirect to login on `401`. BE side: CORS config in `app` | ticket-7-1, ticket-1-1 |

## E8 FE Users and Follows
| ID | Ticket | Delivers | Depends on |
|----|--------|----------|------------|
| ticket-8-1 | Login and register pages | Forms for `POST /v1/auth/register` and `/login`; seeded users usable to log in | ticket-7-2 |
| ticket-8-2 | Profile page | `GET /v1/users/{id}` and `/me`; edit own profile (`PATCH /me`) | ticket-8-1, ticket-1-2 |
| ticket-8-3 | Follow / unfollow and lists | Follow/unfollow button on profile; followers and following lists | ticket-8-2, ticket-2-1, ticket-2-2, ticket-2-3 |

## E9 FE Posts and Feed
| ID | Ticket | Delivers | Depends on |
|----|--------|----------|------------|
| ticket-9-1 | New post page | File picker → request upload → PUT to pre-signed URL → complete → `POST /v1/posts` with caption | ticket-8-1, ticket-3-1, ticket-4-1 |
| ticket-9-2 | Feed page | `GET /v1/feed`, list of posts with image, author, caption; "Load more" using `nextCursor` | ticket-8-1, ticket-6-1 |
| ticket-9-3 | Posts on profile page | List of a user's posts on their profile via `GET /v1/users/{id}/posts`; "Load more" using `nextCursor` | ticket-8-2, ticket-4-3 |

## FE suggested order
```
ticket-7-1 → ticket-7-2 → ticket-8-1 → ticket-8-2 → ticket-8-3
                  ├→ ticket-9-1
                  └→ ticket-9-2
ticket-8-2 → ticket-9-3   (also needs ticket-4-3)
```
Manual smoke flow once all are done: log in as `ann` → new post → log in as `bob` → feed shows it → unfollow `ann` → feed hides it.
