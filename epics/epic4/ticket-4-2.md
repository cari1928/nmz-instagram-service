# ticket-4-2 Outbox relay

**Epic:** E4 Posts · **Depends on:** [ticket-4-1](ticket-4-1.md) (outbox rows), ticket-0-2 (Kafka and the `post-published` topic) · **Next:** ticket-4-3 List user's posts

## Goal
A background job in the app publishes unpublished `outbox_events` rows to Kafka and marks them as published. No event is lost if Kafka is down, and several app instances never publish the same row at the same time.

## Scope
### Polling job (in `posts`)
- A scheduled component runs every `app.outbox.poll-interval` (default 500 ms, fixed delay so runs never overlap) and processes one batch of up to `app.outbox.batch-size` rows (default 100).
- `@EnableScheduling` is added in `app`. `app.outbox.relay.enabled` (default `true`) switches the job off, which the integration tests will use.
- Per run, in **one transaction**:
  1. `SELECT ... FROM outbox_events WHERE published = false ORDER BY created_at, id LIMIT :batch FOR UPDATE SKIP LOCKED` (`JdbcClient`; the partial index from ticket-0-3 serves it);
  2. send each event to Kafka in that order and wait for the broker acknowledgement (timeout 5 s per event);
  3. `UPDATE outbox_events SET published = true` for the events acknowledged;
  4. commit.
- **Failure handling:** at the first event that fails or times out, stop the batch. The events acknowledged before it are marked published and committed; the failed one and the rest stay `published = false` and are retried on the next run. The job never throws out of the scheduler, and it logs a warning with the event id and the cause. Nothing is skipped or dropped.
- **Delivery guarantee:** at-least-once. A crash after Kafka acknowledged but before the commit can publish an event again; the fan-out consumer is idempotent (`ZADD`, ticket-5-1).

### Message format
- Topic `post-published` (3 partitions, created in ticket-0-2).
- **Key:** `authorId` (from the payload), so one author's posts stay ordered within a partition.
- **Value:** the outbox `payload` as is, a JSON string `{ "postId", "authorId", "createdAt" }` (the event in [endpoints.md](../../endpoints.md#phase-3-fan-out-internal)).
- **Header:** `eventId` = the outbox row id, for debugging and later de-duplication.
- Only the `PostPublished` type exists; an unknown type is logged as an error and the batch stops there.

### Producer configuration (in `app`)
- String serializers for key and value (the open choice left in ticket-0-2 is settled here: the payload is already JSON).
- `acks=all`, `enable.idempotence=true`, delivery timeout aligned with the 5 s per-event wait.

### Module layout (in `posts`)
```
posts/
  service/helpers/OutboxRelay            (scheduled job, orchestrates one run)
  service/helpers/OutboxPublisher        (interface) + KafkaOutboxPublisher (KafkaTemplate)
  service/helpers/OutboxProperties       (poll interval, batch size, enabled)
  dao/repository/OutboxRelayRepository   (JdbcClient: lock batch, mark published)
```
- `OutboxPublisher` is an interface so the relay can be unit tested without Kafka.

## Out of scope
- The consumer side (ticket-5-1).
- Deleting old published rows (the table grows; a cleanup job can come later).
- A dead-letter state for rows that can never be published (the schema has no such column).
- Other event types, schema registry or Avro.
- Integration tests (ticket-4-4).

## Tasks
1. `OutboxRelayRepository` with the locking batch query and the mark-published update.
2. `OutboxPublisher` interface and the Kafka implementation (key, header, ack wait).
3. `OutboxRelay` with the transaction, stop-on-first-failure and logging; `OutboxProperties`.
4. `@EnableScheduling` and the producer settings in `app`.
5. Unit tests (below).

## Unit tests (module only, no Spring context, no infra)
- Events are sent in the order returned by the repository, and marked published only after their acknowledgement.
- Empty batch → nothing sent, nothing updated.
- Failure on the Nth event → the first N-1 are marked published, the rest are not, and no exception escapes the run.
- Publisher timeout is treated like a failure.
- Key is the `authorId` from the payload, topic is `post-published`, header `eventId` is the outbox id.
- Unknown event type → error logged, batch stops, nothing from that point is marked.
- The configured batch size is passed to the query; with the relay disabled, no run is scheduled.
- (`@Scheduled` itself and the SQL are exercised in ticket-4-4.)

## Acceptance criteria
Checked by hand (docker compose + `app`), logged in as `ann`, with posts created through ticket-4-1:
- A new post's outbox row changes from `published = false` to `true` within about a second.
- Reading the topic from inside the Kafka container (`kafka-console-consumer` with `print.key=true` and headers) shows one message with key = ann's id and the expected JSON value.
- Several posts by the same author land in the same partition, in creation order.
- With the Kafka container stopped, creating a post still returns `201`, the row stays `published = false`, a warning is logged on each run, and `/actuator/health` stays `UP`. After Kafka is back, the message is delivered and the row is marked.
- 250 unpublished rows inserted by SQL are all published, in batches of at most 100.
- Two app instances started on different ports against the same database publish each event once (no duplicates in the topic).
- With `app.outbox.relay.enabled=false`, rows stay unpublished.
- Unit tests pass with `mvn test`.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- Unit tests in the module; the integration tests come in ticket-4-4.

## Things to be aware of
- **At-least-once, not exactly-once:** a crash between the Kafka ack and the commit can duplicate an event. The consumer must stay idempotent.
- **Ordering is best effort:** per-author order holds with one relay instance. With several instances, `SKIP LOCKED` lets a second instance take later rows while the first still holds earlier ones, so two posts by the same author could be published out of order. Harmless for feeds (scores come from `createdAt`), but do not rely on it.
- **Row locks are held while waiting for Kafka:** up to 5 s per event inside the transaction. The batch size of 100 keeps this bounded; lower it if Kafka is slow.
- **Kafka outage delays events, it does not lose them:** the post is saved and the feed is updated later. Followers see it late, not never.
- **The table only grows:** published rows are never deleted in the small version.
- **The relay runs in the API process:** in the large-scale plan it would be its own worker.

## Deviations
- **`enabled` is a conditional, not a property field:** `app.outbox.relay.enabled` is read by `@ConditionalOnProperty` on `OutboxRelay` (default `true`), so `OutboxProperties` only holds `pollInterval` and `batchSize`. With the flag off the relay bean is not created.
- **"Relay disabled" unit test uses `ApplicationContextRunner`:** a small Spring context with mocked beans (no infrastructure), because the condition can only be exercised through the context.
- **Message value keeps `jsonb` formatting:** the payload is read back as text from the `jsonb` column, so it has Postgres's spacing (`{"postId": "..."}`). Same content as the outbox payload, not byte-identical to what was written.
- **`@EnableScheduling` lives in `SchedulingConfig`** (new class in `app/config`) rather than on the application class.
- **Not checked by hand yet:** Kafka stopped and restarted, two app instances at once, `/actuator/health` while Kafka is down, and the curl steps. A throwaway integration test (since deleted) covered one post plus 250 SQL-inserted rows reaching the topic once each, with the key and `eventId` header.
