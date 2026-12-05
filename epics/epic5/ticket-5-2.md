# ticket-5-2 Fan-out ITs

**Epic:** E5 Fan-out · **Depends on:** [ticket-5-1](ticket-5-1.md), [ticket-4-4](../epic4/ticket-4-4.md) (`PostFlow`, `TopicReader`, relay setup), [ticket-2-4](../epic2/ticket-2-4.md) (`FollowHelper`, `BulkFollowers`), [ticket-0-4](../epic0/ticket-0-4.md) (IT base), [ticket-1-3](../epic1/ticket-1-3.md) (`AuthHelper`) · **Next:** E6 Feed

## Goal
Integration tests in the `it` module for the whole chain from a created post to the followers' Redis feeds: outbox relay, Kafka, the fan-out consumer and Redis. This is the last ticket of E5.

## Scope
All tests extend `AbstractIT`, use the `dev` seed (ann has followers bob, cara, dan, finn; ann follows bob; bob follows ann and cara; eve follows nobody) and rely on `TestDataReset` after each test. The outbox relay and the fan-out consumer both run in the shared context, with the relay poll interval at 100 ms.

### Helpers added here
- `FeedReader`: reads `feed:{userId}` from Redis as a list of `(postId, score)` newest first, and lists all `feed:*` keys with `SCAN`.
- `FanoutBarrier`: `awaitIdle()` waits until no outbox row is unpublished **and** the `fanout` consumer group has no lag (committed offsets equal the end offsets, read with the Kafka admin client). The offset is committed only after an event is fully processed, so zero lag means the fan-out has finished.
- `TopicWriter`: a plain Kafka producer on the shared broker, for sending raw messages (duplicates, garbage) to `post-published`.
- `TestDataReset` (extended): calls `FanoutBarrier.awaitIdle()` **first**, then cleans the database and flushes Redis. Without this, a fan-out still in flight when a test ends would write into Redis after the flush and leak into the next test.
- `BulkFollowers` (from ticket-2-4) is reused for the large fan-outs.

### `FanoutFeedIT` (core behavior)
- **Followers and author:** `ann` posts → within the Awaitility timeout the post id is in `feed:{bob}`, `feed:{cara}`, `feed:{dan}`, `feed:{finn}` and `feed:{ann}`; no `feed:{eve}` key exists. The keys are sorted sets whose members are the plain post id.
- **Score:** each entry's score equals the post's `created_at` in epoch milliseconds.
- **Order:** three posts by ann a few milliseconds apart come back newest first from every follower's feed.
- **Direction:** `bob` posts → his post reaches `feed:{ann}` (ann follows bob) and `feed:{bob}`, but not `feed:{cara}` (bob follows cara, not the other way round).
- **No followers:** `eve` posts → only `feed:{eve}` exists.
- **Followers at processing time:** `eve` follows `ann`; the next post reaches `feed:{eve}` and the earlier post does not. After `eve` unfollows, the following post does not reach her, and the entries she already had stay (nothing is removed).
- **Interleaved authors:** posts by ann and bob in turn end up in the feeds their follow graph says, nothing more.
- **Redelivery is harmless:** the real message of a post is sent again five times with `TopicWriter`; once the consumer is idle, every feed still has exactly one entry for that post (`ZCARD` unchanged).
- **Trimming:** `feed:{bob}` pre-filled with 800 low-score dummy entries; after ann posts, `ZCARD` is still 800, the new post is present and the lowest-score dummy is gone.
- **Bad messages:** a message with text that is not JSON, and a JSON message missing `postId`, are skipped; a valid post sent afterwards is still fanned out, and the consumer group's lag returns to 0.
- **Large fan-outs** (the slowest tests): with `BulkFollowers` making ann's follower count exactly 2000 (two full pages, then an empty third lookup) and, in a second test, 2500 (a partial last page), one post lands in every follower's feed and in ann's own: the number of `feed:*` keys equals followers + 1, and each has one entry.

### `FanoutWiringIT` (consumer setup)
- The consumer group named in `app.fanout.group-id` exists, is `Stable`, and has all 3 partitions of `post-published` assigned.
- After a post is processed, the group's committed offsets equal the end offsets (lag 0).

## Out of scope
- Reading the feed, hydration and the unfollow filter (ticket-6-2 and ticket-6-3).
- Redis outage with retries and skipping: the shared Redis container cannot be stopped between tests, so this stays with the unit tests and the manual acceptance of ticket-5-1.
- Two consumer instances, Kafka outages, load or performance testing.

## Tasks
1. `FeedReader`, `FanoutBarrier` and `TopicWriter`.
2. Extend `TestDataReset` with the barrier (and check it cleans `outbox_events`, `posts`, `media`, the bucket and Redis).
3. `FanoutFeedIT` with the cases above.
4. `FanoutWiringIT`.
5. Verify the tests are order-independent (run twice and in shuffled order), and run `FanoutFeedIT` several times in a row to check for flakiness.

## Acceptance criteria
- `mvn verify` from `instagram-service/` passes with Docker running; all new ITs are green.
- Running the IT suite twice in a row gives the same result; afterwards Redis is empty and the database is back to the seed state, also after the large fan-out tests.
- No feed entry leaks between tests: a temporary test that asserts there are no `feed:*` keys at its start passes when it runs after every other IT class (then it is deleted).
- Tests pass in any order (Failsafe run-order randomized once, by hand) and none relies on data created by another test or on old messages in the topic.
- `FanoutFeedIT` passes repeatedly (run the class several times in a row).
- `mvn test` still starts no containers.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- When this ticket is `DONE`, E5 is `DONE`: update the status in [epic-5.md](epic-5.md) and in the epic map in [epics.md](../../epics.md#epic-map).

## Things to be aware of
- **The barrier is what keeps tests independent:** the relay and the consumer work asynchronously, so a test can finish while its fan-out is still running. `TestDataReset` waits for the outbox and the consumer lag to drain before cleaning up; if it times out it should log a warning and continue instead of hiding the test's own result.
- **This also protects the earlier IT classes:** every test that creates a post now triggers a fan-out, so the barrier in `TestDataReset` applies to the posts ITs of ticket-4-4 as well.
- **The poison-row test of ticket-4-4 interacts with the barrier:** an unpublished row of unknown type keeps the outbox from draining, so that test must delete it before it ends.
- **Duplicate and garbage messages are injected with `TopicWriter`,** bypassing the outbox; the duplicates reuse the payload of a real post.
- **Compare scores at millisecond precision:** the database `created_at` has microseconds, the feed score is in milliseconds.
- **Failsafe must not run classes in parallel,** because all classes share one consumer group, one Redis and one topic.
- **The large fan-outs are the slowest tests in the suite,** and `TestDataReset` has to delete thousands of users afterwards; keep them to these two cases.
- **Retry-then-skip on Redis errors is not covered here:** only the unit tests (ticket-5-1) and the manual check cover it.
