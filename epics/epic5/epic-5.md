# E5 Fan-out

The Kafka consumer that turns a `PostPublished` event into entries in the followers' (and the author's) Redis feeds. Lives in the `fanout` module (depends on `common`, `users` and `posts`).

Back to [epic map](../../epics.md#epic-map)

## Ticket map
Status: `TODO` · `IN PROGRESS` · `DONE`

| Ticket | Name | Depends on | Status |
|--------|------|------------|--------|
| [ticket-5-1](ticket-5-1.md) | Fan-out consumer | ticket-4-2, ticket-2-3 | DONE |
| [ticket-5-2](ticket-5-2.md) | Fan-out ITs | ticket-5-1 | DONE |

Epic status: `DONE`. It moves to `IN PROGRESS` with the first ticket started and to `DONE` when all tickets are `DONE`.
