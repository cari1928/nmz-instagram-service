# E6 Feed

Reading the feed: `GET /v1/feed` assembles a user's feed from the Redis lists that fan-out wrote, filters and hydrates it, and the end-to-end scenario test that proves the whole flow. Lives in the `feed` module (depends on `common`, `users` and `posts`).

Back to [epic map](../../epics.md#epic-map)

## Ticket map
Status: `TODO` · `IN PROGRESS` · `DONE`

| Ticket | Name | Depends on | Status |
|--------|------|------------|--------|
| [ticket-6-1](ticket-6-1.md) | Read feed | ticket-5-1 | DONE |
| [ticket-6-2](ticket-6-2.md) | Feed ITs | ticket-6-1, ticket-5-2 | DONE |
| [ticket-6-3](ticket-6-3.md) | End-to-end scenario IT | ticket-6-2, ticket-2-4, ticket-3-2, ticket-4-4 | DONE |

Epic status: `DONE`. It moves to `IN PROGRESS` with the first ticket started and to `DONE` when all tickets are `DONE`.
