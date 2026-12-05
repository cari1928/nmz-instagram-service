# ticket-6-3 End-to-end scenario IT

**Epic:** E6 Feed · **Depends on:** [ticket-6-2](ticket-6-2.md), [ticket-2-4](../epic2/ticket-2-4.md), [ticket-3-2](../epic3/ticket-3-2.md), [ticket-4-4](../epic4/ticket-4-4.md), [ticket-5-2](../epic5/ticket-5-2.md) (`FanoutBarrier`) · **Next:** none (last backend ticket)

## Goal
One integration test class that proves the scenario this project started from: **A uploads a picture and posts it, and it ends up in B's feed**, plus the follow and unfollow cases around it. It goes through the public HTTP API only, with real Postgres, Redis, Kafka and the S3 store behind it.

## Scope
`EndToEndScenarioIT` extends `AbstractIT`, uses the `dev` seed (ann is followed by bob, cara, dan and finn; ann follows bob; bob follows ann and cara; cara follows ann; eve follows nobody) and relies on `TestDataReset` after each test.

- **Actions and assertions use HTTP only** (`AuthHelper`, `PostFlow`, `FollowHelper`, `FeedClient`). Direct database or Redis access is limited to the final consistency check and the cleanup.
- **Waiting for async work:** to see something arrive, poll the API (for example `GET /v1/feed`) with Awaitility, timeout about 10 s. To prove something did **not** arrive, first wait for the pipeline to be idle with `FanoutBarrier.awaitIdle()` (outbox drained, consumer lag zero) and then assert; an absence check without that is meaningless.
- Images are real (`ImageFixtures`), so the S3 store, the 1080 px rendition and the media URLs are part of the path.

### Scenario 1: the core flow
1. `ann` uploads a 2000×1500 JPEG (create upload, `PUT` to the pre-signed URL, complete) and creates a post with a caption.
2. `bob`'s feed (polled) contains the post: it is the first item, with author `ann`, the caption, `createdAt`, and a media URL that downloads a JPEG of 1080×810.
3. `ann`'s own feed contains it, and so do `cara`'s, `dan`'s and `finn`'s; `eve`'s feed is empty.
4. `GET /v1/users/{annId}/posts` lists the post and `GET /v1/posts/{postId}` returns it.
5. `bob` unfollows `ann`: his feed no longer shows the post; ann's profile shows one follower less. `bob` follows `ann` again: the post is back, and the counters are the original ones.
6. `eve` follows `ann`: her feed still does not contain the earlier post (no backfill). `ann` publishes a second post: `eve`'s feed contains only the second one, and `bob`'s feed contains both, newest first.
7. Replaying the creation of the second post with the same `Idempotency-Key` returns `200` with the same `postId`, and no feed contains it twice.

### Scenario 2: a brand-new user
1. Register `zed`, log in, follow `ann`.
2. `ann` publishes a post → `zed`'s feed contains it.
3. `zed` publishes a post → `zed`'s own feed contains it, `ann`'s feed does not (ann does not follow zed); after `ann` follows `zed`, the next post by `zed` reaches `ann`.
4. The profile counters of `ann` and `zed` match the follows made.

### Scenario 3: several authors interleaved
- `ann`, `bob` and `cara` publish alternately (a few milliseconds apart). Then:
  - `bob` (follows ann and cara) sees all three authors' posts, interleaved, newest first;
  - `cara` (follows ann) sees her own and ann's posts, not bob's;
  - `ann` (follows bob) sees her own and bob's posts, not cara's;
  - `eve` sees nothing. Every feed is in descending `createdAt` order.

### Scenario 4: a burst
- `ann` publishes 10 posts in quick succession (small images). `bob`'s feed, walked with `limit=3` across pages, contains all 10 exactly once, newest first; `cara`'s and `dan`'s feeds contain the same 10.

### Final consistency check (after the scenarios, in each test's `@AfterEach`, before the reset)
- Every user's `follower_count` and `following_count` equal the real number of `follows` rows.
- No outbox row is left unpublished, and the `fanout` group has no lag.
- No `feed:*` entry appears twice in a feed, and no feed contains a post id that is not in `posts`.

## Out of scope
- The FE.
- Failure injection (Kafka or Redis outage, two app instances); these stay in the manual acceptance of tickets 4-2 and 5-1.
- Load or performance testing.

## Tasks
1. `EndToEndScenarioIT` with the four scenarios, built on the helpers from the earlier IT tickets.
2. A `consistency check` helper used by every test in the class.
3. Verify the tests are order-independent (run twice and in shuffled order) and run the class several times in a row to look for flakiness.

## Acceptance criteria
- `mvn verify` from `instagram-service/` passes with Docker running; the class is green.
- Running the IT suite twice in a row gives the same result; afterwards Redis, `posts`, `media` and `outbox_events` are empty, the bucket has no objects, and the seed users and follows are intact.
- Tests pass in any order (Failsafe run-order randomized once, by hand).
- The class passes repeatedly (run it several times in a row), so timing is not a source of flakiness.
- Every absence assertion is preceded by `FanoutBarrier.awaitIdle()`.
- `mvn test` still starts no containers.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- When this ticket is `DONE`, E6 is `DONE`: update the status in [epic-6.md](epic-6.md) and in the epic map in [epics.md](../../epics.md#epic-map). The backend scenario the project was built around is then proven end to end.

## Things to be aware of
- **This class is the slowest in the suite:** real uploads, rendition generation, the relay, Kafka and fan-out are all involved, and scenario 4 uploads ten images.
- **Absence needs the barrier:** a post that has not arrived yet looks the same as a post that never will; always wait for the pipeline to be idle before asserting that something is missing.
- **Order of posts made milliseconds apart depends on the clock:** keep a small pause between posts that are compared by time, and compare by `createdAt` descending (ties fall back to the post id).
- **A failure here can come from any earlier epic:** the media upload, the outbox relay, the consumer or the feed read. The earlier IT classes are the place to localize it.
- **Data is created through the public API only,** so registered users such as `zed` and all posts must be removed by `TestDataReset`; check that it deletes non-seed users and their follows.
- **Redis outage and Kafka outage are not tested here:** they cannot be simulated with shared singleton containers.
