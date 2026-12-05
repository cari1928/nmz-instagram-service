# E2 Follows

Follow and unfollow users, and list followers and following. The follower paging built here is also what fan-out (E5) uses. Lives in the `users` module.

Back to [epic map](../../epics.md#epic-map)

## Ticket map
Status: `TODO` · `IN PROGRESS` · `DONE`

| Ticket | Name | Depends on | Status |
|--------|------|------------|--------|
| [ticket-2-1](ticket-2-1.md) | POST follow | ticket-1-2 | DONE |
| [ticket-2-2](ticket-2-2.md) | DELETE follow | ticket-2-1 | DONE |
| [ticket-2-3](ticket-2-3.md) | List followers / following | ticket-2-1 | DONE |
| [ticket-2-4](ticket-2-4.md) | Follows ITs | ticket-2-2, ticket-2-3 | DONE |

Epic status: `DONE`. It moves to `IN PROGRESS` with the first ticket started and to `DONE` when all tickets are `DONE`.
