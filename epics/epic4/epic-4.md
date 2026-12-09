# E4 Posts

Creating and reading posts, the transactional outbox and its relay to Kafka, and the helper endpoint to list a user's posts. Lives in the `posts` module (depends on `users` and `media`).

Back to [epic map](../../epics.md#epic-map)

## Ticket map
Status: `TODO` · `IN PROGRESS` · `DONE`

| Ticket | Name | Depends on | Status |
|--------|------|------------|--------|
| [ticket-4-1](ticket-4-1.md) | POST post | ticket-3-1 | DONE |
| [ticket-4-2](ticket-4-2.md) | Outbox relay | ticket-4-1 | DONE |
| [ticket-4-3](ticket-4-3.md) | List user's posts | ticket-4-1 | DONE |
| [ticket-4-4](ticket-4-4.md) | Posts and outbox ITs | ticket-4-2, ticket-4-3 | DONE |
| [ticket-4-5](ticket-4-5.md) | PATCH post caption | ticket-4-1, ticket-4-4 | TODO |

Epic status: `IN PROGRESS`. It moves to `IN PROGRESS` with the first ticket started and to `DONE` when all tickets are `DONE`.
