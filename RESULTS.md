# Results

A small working version of Instagram, built with a backend focus. The scenario: **B follows A, A posts a picture, it ends up in B's feed.**

## Index
- [Outcome](#outcome)
- [Final results](#final-results)
- [How we worked](#how-we-worked)
- [What was built (BE)](#what-was-built-be)
- [Key decisions](#key-decisions)
- [Known gaps and caveats](#known-gaps-and-caveats)
- [Frontend](#frontend)

## Outcome
- All backend epics (E0 to E6) and their tickets are `DONE`.
- Unit tests, integration tests and the end-to-end scenario pass.
- The four phases work through the public API: A uploads media, A creates the post, the server fans it out to followers, B reads the feed.

## Final results
Counts come from a fresh `mvn verify` run in `instagram-service/` (exit code 0, Docker running), read from the Surefire and Failsafe reports.

| Module | Test classes | Tests | Failures / errors / skipped |
|--------|-------------:|------:|:---------------------------:|
| common | 2 | 10 | 0 / 0 / 0 |
| users | 11 | 76 | 0 / 0 / 0 |
| media | 3 | 19 | 0 / 0 / 0 |
| posts | 5 | 36 | 0 / 0 / 0 |
| fanout | 3 | 17 | 0 / 0 / 0 |
| feed | 2 | 13 | 0 / 0 / 0 |
| **Unit total** | **26** | **171** | **0 / 0 / 0** |
| `it` (integration, Failsafe) | 22 | 135 | 0 / 0 / 0 |
| **All** | **48** | **306** | **0 / 0 / 0** |

- The integration classes cover auth, users, follows, media, posts, the outbox relay, fan-out, the feed (read, paging, filtering, cache) and `EndToEndScenarioIT`.
- The end-to-end test goes through the HTTP API only: a real upload, a 1080 px rendition, the outbox relay, Kafka, fan-out and the feed read. It also checks unfollow, re-follow, no backfill for new followers, idempotent replay, a burst of posts and final consistency.

## How we worked
1. **Discussed the scenario first:** client/server interactions, requests, responses and background jobs, then split into 4 phases.
2. **Wrote the docs before any code:**
   - `design.md`: requirements, microservices, stack, fan-out strategy, sequence diagrams, caching.
   - `endpoints.md`: every method, path, request and response.
   - `data-model.md`: ERD, tables, seed data, Redis keys.
3. **Chose a small build scope** and kept the large-scale plan in the design as a note. The large plan is hybrid fan-out (push for normal accounts, pull for celebrities). The small version is pure fan-out on write.
4. **Planned in `epics.md`:** an epic map, open questions sorted by priority (all resolved before coding), and a definition of done.
5. **One folder per epic, one file per ticket** (`epics/epicN/ticket-N-M.md`). Each ticket has goal, scope, out of scope, tasks, acceptance criteria and definition of done.
6. **Every ticket ends with "Things to be aware of":** the risks, traps and limits known at that point.
7. **The last ticket of each epic is its integration tests.** All ITs live in the `it` module and feature modules hold only unit tests. This replaced a separate IT epic at the end.
8. **Implementation notes and deviations were written back into the tickets** by whoever implemented them, so the ticket files are also the project log.

## What was built (BE)
Java 21, Spring Boot 4, Maven multi-module (`common`, `users`, `media`, `posts`, `fanout`, `feed`, `app`, `it`). Postgres with Liquibase, Redis, Kafka, and LocalStack S3.

| Epic | Result |
|------|--------|
| E0 Foundation | Multi-module skeleton, docker compose, schema and seed (6 users), IT base with shared containers |
| E1 Users | Register and login (JWT), profile CRUD, Redis cache-aside for profiles |
| E2 Follows | Follow, unfollow, followers and following lists with keyset pagination |
| E3 Media | Pre-signed PUT upload, `complete` generates a 1080 px JPEG rendition |
| E4 Posts | Create post with required `Idempotency-Key`, outbox table and relay to Kafka, list a user's posts |
| E5 Fan-out | Kafka consumer writes to followers' `feed:{userId}` sorted sets (capped about 800), 3 retries then skip |
| E6 Feed | `GET /v1/feed` reads Redis, filters unfollowed authors and non-published posts, hydrates in batches, cursor paging |

## Key decisions
- **IDs and errors:** random UUID v4, RFC 7807 problem+json.
- **Auth:** HS256 access token only (1 hour), login by email.
- **Pagination:** keyset with opaque Base64 `epochMs:uuid` cursors, default 20, max 50.
- **Reliable publishing:** transactional outbox, so a post is never saved without its event.
- **Feed read:** unfollowed and deleted content is filtered at read time instead of being removed from Redis; the author sees their own posts.
- **Avatars dropped** from the small version (`avatarUrl` is always null). This avoided a module cycle between `users` and `media`.
- **LocalStack instead of MinIO** for S3.
- **ITs share containers and a cached Spring context.** The relay and the consumer always run, and a fan-out barrier makes each test reset wait until async work is done.

## Known gaps and caveats
- **Single code base:** `instagram-service/` is the final code; the support copy `instagram-service-2/` was only used while the main repo caught up and is being removed.
- **Bucket policies are not enforced** by LocalStack locally (accepted for this small version).
- **No database fallback for the feed:** if Redis is down, `GET /v1/feed` returns `503`. This is covered by unit tests but not by an IT, because Redis is a shared container.
- **Not demonstrated in some tickets:** shuffled-order and run-twice checks, the empty-Redis check after the suite, and `mvn test` starting no containers (noted in ticket-6-2). Several tickets also record manual curl checks as not done.
- **Not in scope:** ranking, hybrid pull for celebrities, backfilling a new follower's feed, a DLQ, refresh tokens, likes and comments.
- **Eventual consistency:** a post reaches followers' feeds a second or two after it is created.

## Frontend
Secondary scope, React + TypeScript with plain CSS and no automated tests (manual checks only).
- E7 (skeleton, API client and auth) and E8 (login, register, profile, follows) are `DONE`.
- E9 (new post, feed, posts on profile) tickets are marked `IN PROGRESS`. Their notes record manual checks of upload, feed, paging, unfollow filtering and error states, run against a backend build of the same code.
- The direct browser upload to the S3 endpoint worked with LocalStack's CORS rule.
