# ticket-5-1 Fan-out consumer

**Epic:** E5 Fan-out · **Depends on:** [ticket-4-2](../epic4/ticket-4-2.md) (`PostPublished` events on Kafka), [ticket-2-3](../epic2/ticket-2-3.md) (`FollowerLookup`), ticket-0-2 (Kafka and Redis) · **Next:** ticket-5-2 Fan-out ITs

## Goal
When a post is published, its id is added to the Redis feed of every follower of the author and to the author's own feed, newest first and capped in size. This is the "fan-out on write" step of [design.md](../../design.md#fan-out-strategy-large-scale-plan). Reading the feed is ticket-6-1.

## Scope
### Consumer
- A Kafka listener in `fanout` on topic `post-published`, consumer group `fanout` (`app.fanout.group-id`), with concurrency 3 to match the 3 partitions (`app.fanout.concurrency`). Consumer settings in `app`: `auto-offset-reset: earliest`, auto-commit off (the listener container commits after each record is processed), string deserializers.
- Message (from ticket-4-2): key `authorId`, JSON value `{ "postId", "authorId", "createdAt" }`, header `eventId`. The listener parses the JSON itself; a deserialization problem is a bad payload, not a Kafka error.

### Fan-out of one event
1. Parse the payload; `score` = `createdAt` as epoch milliseconds. No database read of the post is needed.
2. Write the post to the **author's own feed**: `ZADD feed:{authorId} score postId` (decision #10).
3. Page through the author's followers with `FollowerLookup.findFollowerIds(authorId, afterId, 1000)`, starting with `afterId = null`, using the last id of each page as the next `afterId`, until a page has fewer than 1000 ids.
4. For each page, in one Redis pipeline: `ZADD feed:{followerId} score postId` for every follower, then trim each feed to the newest entries (`ZREMRANGEBYRANK feed:{id} 0 -(max+1)`, `max` = `app.fanout.feed-max-size`, default 800).
5. When all pages are done, the offset is committed.

- Redis `feed:*` is written directly (not cache-aside); feeds can be rebuilt from Postgres in principle, but no rebuild job exists in the small version.
- **Idempotent:** `ZADD` of the same member with the same score changes nothing, so a redelivered or retried event cannot create duplicates. The followers list is read when the event is processed, not when the post was created.

### Failure handling (decision #11)
- Retryable failures (Redis or database errors): **3 retries** (fixed back-off, `app.fanout.retry-backoff`, default 1 s), then the error is logged with `eventId`, `postId` and the cause, and the record is **skipped** (offset committed). The DLQ is deferred.
- Not retried, skipped at once with an error log: unparseable JSON or missing fields (`postId`, `authorId`, `createdAt`).
- A skipped event can leave the post missing from some feeds (the ones not yet written). Accepted for the small version.

### Module layout (in `fanout`)
```
fanout/
  listener/PostPublishedListener            (@KafkaListener, parses and delegates)
  service/FanoutService, impl/FanoutServiceImpl     (author feed, follower paging loop)
  service/helpers/FeedStore (interface), RedisFeedStore (pipeline: ZADD + trim)
  service/helpers/FanoutProperties          (group id, concurrency, feed max size, retry settings)
  dto/PostPublishedEvent                    (postId, authorId, createdAt)
  FanoutKafkaConfig                         (error handler: 3 retries then skip, non-retryable classification)
```
- `FeedStore` is an interface so `FanoutServiceImpl` can be unit tested without Redis.
- The page size (1000) is the cap of `FollowerLookup`.

## Out of scope
- Reading the feed, hydration, filtering of unfollowed authors (ticket-6-1).
- Integration tests (ticket-5-2).
- Backfilling a new follower's feed, removing posts on unfollow or delete, rebuilding feeds.
- The hybrid pull path for large accounts, a DLQ, per-follower rate limiting.

## Tasks
1. `PostPublishedEvent`, `FanoutProperties`, and the payload parsing.
2. `FeedStore` and `RedisFeedStore` (pipelined `ZADD` + trim).
3. `FanoutServiceImpl` (author feed, paging loop).
4. `PostPublishedListener` and `FanoutKafkaConfig` (retry, skip, non-retryable errors); consumer settings in `app`.
5. Unit tests (below).

## Unit tests (module only, no Spring context, no infra)
- `FanoutServiceImpl`: writes the author's feed first; calls `FollowerLookup` with `afterId = null`, then with the last id of each page; stops on a page shorter than 1000; a page of exactly 1000 triggers one more call, which returns empty; no followers → only the author's feed is written; the score is the epoch milliseconds of `createdAt`; every page is passed to the store with the configured max size.
- Same event processed twice → the same store calls twice, no extra logic that could break idempotency.
- Listener / payload parsing: a valid payload is parsed; invalid JSON and each missing field are classified as not retryable.
- `FanoutKafkaConfig`: the error handler retries exactly 3 times with the configured back-off, then skips; the bad-payload exception is in the non-retryable list.
- (The Redis commands themselves and the Kafka wiring are exercised in ticket-5-2.)

## Acceptance criteria
Checked by hand (docker compose + `app`), logged in as `ann`; Redis inspected with `redis-cli`:
- A new post by ann (ticket-4-1 flow) appears, within about a second of the outbox relay, in `feed:{bob}`, `feed:{cara}`, `feed:{dan}`, `feed:{finn}` and in ann's own `feed:{ann}` (`ZRANGE ... WITHSCORES`), with score = the post's `createdAt` in milliseconds. `feed:{eve}` does not exist.
- After `eve` follows ann, the next post reaches `feed:{eve}`; the post made before does not. After she unfollows, the following post does not reach her.
- Trimming: fill `feed:{bob}` with 800 dummy entries of low score, publish a post; `ZCARD` stays 800, the new post is present and the lowest-scored entry is gone.
- Redelivery: republish the same message (`kafka-console-producer`, or reset the group offsets); `ZCARD` of the feeds does not change.
- Large fan-out: with 2500 extra followers inserted by SQL, one post lands in all 2500 feeds plus ann's.
- A garbage message (`not json`) sent to the topic is logged as an error and skipped; the next valid event is still processed.
- With Redis stopped while a post is published: three retries are logged, then the event is skipped; the app and `/actuator/health` stay `UP`, and consumption continues once Redis is back.
- Two app instances in the same group each process some partitions, and each event is fanned out once.
- Unit tests pass with `mvn test`.

## Definition of done
- Meets the acceptance criteria and was checked by hand; test data and feeds are cleaned up afterwards.
- Unit tests in the module; the integration tests come in ticket-5-2.

## Things to be aware of
- **Skipped events leave holes:** after 3 failed retries the event is dropped, so some followers may never get that post in their feed. There is no DLQ and no repair job in the small version.
- **At-least-once delivery:** the same event can arrive twice (relay or consumer restart); `ZADD` makes that harmless.
- **The followers list is a snapshot at processing time:** someone who followed after the post but before processing gets it; someone who unfollowed in between does not.
- **The post is not checked in the database:** a post deleted before fan-out still lands in feeds; the read-time filter in ticket-6-1 hides it.
- **Trimming drops the oldest entries silently,** so a follower inactive for a long time loses old posts from the feed.
- **Replay from the beginning:** `auto-offset-reset: earliest` means a new consumer group (or lost offsets) re-fans-out every event still in the topic; harmless but slow, and feeds fill with old posts.
- **Write amplification:** one post costs one Redis write per follower (plus a trim). Fine for the seed users; very large accounts are the case the hybrid pull path would handle in the large-scale plan.
- **The consumer runs in the API process,** with 3 listener threads; in the large-scale plan it is its own worker.

## Deviations
- **`FanoutKafkaConfig.build(properties, recoverer)`:** a package-private factory the `@Bean` method delegates to, so the unit test can pass a counting recoverer and check "1 attempt + 3 retries, then skip" (4 deliveries) and "bad payload skipped at once" (1 delivery).
- **Listener takes only the payload string:** the `eventId` header is not read by the listener; it appears only in the skip log written by the error handler's recoverer (and `postId` is in the logged record value).
- **Feed owners are written through one `FeedStore.addAndTrim(Collection, ...)` call:** the author's feed is a one-element call, each follower page another; the author's feed is trimmed like the others.
- **Not checked by hand yet:** follow/unfollow effects on later posts, Redis stopped while a post is published (3 retries then skip), two app instances in one group, and the `redis-cli` / curl steps. A throwaway integration test (since deleted) covered: a post reaching bob, cara, dan, finn and ann's feed with the right score and none for eve; trimming at 800; redelivery not changing `ZCARD`; a garbage message skipped without blocking the next event; and 2504 followers all receiving one post.
