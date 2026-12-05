# ticket-0-3 Initial schema + seed

**Epic:** E0 Foundation · **Depends on:** [ticket-0-2](ticket-0-2.md) · **Next:** [ticket-0-4 IT module setup](ticket-0-4.md)

## Goal
The app creates the full database schema on startup through Liquibase, and in the `dev` context it also loads the 6 seed users and their follows. No JPA entities and no endpoints yet.

## Scope
### Liquibase layout (master in YAML, module changelogs in formatted SQL)
```
app/src/main/resources/db/changelog/db.changelog-master.yaml
users/src/main/resources/db/changelog/users/ticket-0-3-init-schema.sql
media/src/main/resources/db/changelog/media/ticket-0-3-init-schema.sql
posts/src/main/resources/db/changelog/posts/ticket-0-3-init-schema.sql
```
- The master changelog in `app` includes the module changelogs in dependency order: **users → media → posts**.
- `fanout` and `feed` own no tables, so they have no changelog.
- ChangeSet id convention: `<module>-<NNN>-<description>` (e.g. `users-001-create-users`), author `dev`.
- Add `liquibase-core` to `app`; config: `spring.liquibase.change-log` pointing at the master file and `spring.liquibase.contexts=dev` in the default (dev) profile.

### Tables
Exactly as in [data-model.md](../../data-model.md). Implementation decisions:
- **IDs:** `uuid` columns, no database default (the app generates random UUIDs).
- **Enums** (`media.status`, `posts.status`): `varchar(20)` + `CHECK` constraint (simpler with JPA `@Enumerated(STRING)` than native Postgres enums).
- **Timestamps:** `timestamptz`, `created_at` defaults to `now()`.
- **Circular reference:** `users.avatar_media_id → media.id` while `media.owner_id → users.id`. Create `users` without that FK, and add the FK in the **media** changelog after `media` exists.

| Module | Table | Constraints and indexes |
|--------|-------|-------------------------|
| users | `users` | PK `id`; unique `username`, unique `email`; counters default 0; `is_celebrity` default false |
| users | `follows` | PK `(follower_id, followee_id)`; FKs to `users`; index `(followee_id, follower_id)`; CHECK `follower_id <> followee_id` |
| media | `media` | PK `id`; FK `owner_id → users`; status CHECK (`UPLOADING`, `PROCESSING`, `READY`, `FAILED`); then add FK `users.avatar_media_id → media.id` |
| posts | `posts` | PK `id`; FK `author_id → users`; unique `media_id` (FK to `media`); status CHECK (`PROCESSING`, `PUBLISHED`, `DELETED`); unique `(author_id, idempotency_key)`; index `(author_id, created_at DESC)` |
| posts | `outbox_events` | PK `id`; `aggregate_id` is a plain uuid (no FK); `published` default false; partial index on `(created_at) WHERE published = false` for the relay |

### Seed data (context `dev`)
Defined in the `users` changelog, in changeSets tagged `context: dev`. Matches [design.md](../../design.md#seed-data-dev) and [data-model.md](../../data-model.md#seed-data-dev).

- All users: password `password123`, bcrypt hash **generated once** and committed in the changelog (not computed at startup).
- Fixed UUIDs so tests can refer to them:

| username | id | followers | following |
|----------|----|-----------|-----------|
| ann | `00000000-0000-4000-8000-000000000001` | 4 | 1 |
| bob | `00000000-0000-4000-8000-000000000002` | 1 | 2 |
| cara | `00000000-0000-4000-8000-000000000003` | 1 | 1 |
| dan | `00000000-0000-4000-8000-000000000004` | 0 | 1 |
| eve | `00000000-0000-4000-8000-000000000005` | 0 | 0 |
| finn | `00000000-0000-4000-8000-000000000006` | 0 | 1 |

- Follows (follower → followee): bob→ann, cara→ann, dan→ann, finn→ann, ann→bob, bob→cara.
- Users and follows go in the same changelog, users first.
- No posts and no media are seeded.

## Out of scope
- JPA entities and repositories (they arrive with each feature ticket).
- Setting `ddl-auto` to `validate` (revisit once entities exist).
- Testcontainers and automated tests (ticket-0-4).
- Login using the seed users (ticket-1-1).

## Tasks
1. Add `liquibase-core` and the Liquibase config to `app`.
2. Create the master changelog and the three module changelogs with the includes in dependency order.
3. Write the table changeSets, with indexes, CHECKs and the late-added avatar FK.
4. Generate the bcrypt hash for `password123` once and write the seed changeSets (`context: dev`).
5. Add a short note on how to reset the database (`docker compose down -v`) to the README or the compose comments.

## Acceptance criteria
- With the stack from ticket-0-2 up, starting `app` applies all changeSets without errors; `DATABASECHANGELOG` lists them in order.
- The five tables exist (`users`, `follows`, `media`, `posts`, `outbox_events`) with the constraints and indexes above (check with `\d <table>` in `psql`).
- With context `dev`: the 6 users and 6 follows exist, and each user's `follower_count` / `following_count` equals the real number of rows in `follows` (a count query per user matches).
- Without the `dev` context (e.g. `spring.liquibase.contexts=prod`): schema is created, but `users` and `follows` are empty.
- Restarting the app a second time applies nothing new.
- Inserting a self-follow, a duplicate follow, a duplicate username or an invalid status value is rejected by the database.
- The stored hash verifies against `password123` (checked once by hand with a bcrypt tool).

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- No automated tests in this ticket (SQL only); the schema and seed are exercised by the smoke test in ticket-0-4.

## Implementation notes
- **Dependency:** added `spring-boot-starter-liquibase` (not bare `liquibase-core`). In Spring Boot 4 the Liquibase auto-configuration lives in a separate module that the starter pulls in; `liquibase-core` alone would not run the migrations on startup.
- **Context config:** `spring.liquibase.contexts` defaults to `dev` and is overridable with the `LIQUIBASE_CONTEXTS` env var (e.g. `prod`).
- **Hash:** bcrypt (cost 10) of `password123`, generated once with `htpasswd -bnBC 10` and committed with the `$2a$` prefix (what Spring's `BCryptPasswordEncoder` produces). All six seed users share it.
- **Seed emails:** `<username>@example.com`; `full_name` is the capitalised username.
- **SQL changelogs:** module changelogs are Liquibase formatted SQL, one `ticket-0-3-init-schema.sql` per module (`--liquibase formatted sql`, `--changeset dev:<id>`, `context:dev` on the seed changeSets); plain SQL is easier to read than YAML for CHECKs, the DESC index and the partial index. The master stays YAML because it only holds the ordered includes. Constraints without an explicit name (FKs, PKs of `users`/`media`/`posts`/`outbox_events`) get Postgres default names.
- `posts.idempotency_key` is `NOT NULL` (the header is required on post creation).

### Verified by hand
- After switching YAML to SQL (new file paths, so the dev schema was dropped and recreated), re-ran every check below.
- First start applied all 8 changeSets in order (`users-001..004`, `media-001..002`, `posts-001..002`); `DATABASECHANGELOG` lists them in that order.
- Five tables exist; PKs, FKs, uniques, CHECKs and the three indexes match the table above (checked via `pg_constraint` / `pg_indexes`).
- `dev` context: 6 users and 6 follows; each user's counters equal the real `follows` row counts.
- `LIQUIBASE_CONTEXTS=prod` on a fresh database: 5 tables, 0 users, 0 follows.
- Second start: `DATABASECHANGELOG` stays at 8 rows, nothing applied.
- Rejected by the DB: self-follow (`ck_follows_no_self`), duplicate follow (`pk_follows`), duplicate username (`uq_users_username`), invalid media status (`ck_media_status`).
- Stored hash verifies against `password123` and fails for a wrong password (`htpasswd -bv`).

## Things to be aware of
- **Never edit an applied changeSet:** Liquibase checksums them, and an edited one fails on the next start. Add a new changeSet instead. (Switching the changelogs from YAML to SQL changed the file paths, which is why the dev schema had to be recreated once.)
- **The default context is `dev`:** the seed users load unless `LIQUIBASE_CONTEXTS` is overridden (for example `prod`). A real deployment must override it.
- **Seed counters must match the seed follows:** changing the seed follows means changing the seeded `follower_count` / `following_count` too.
- **One shared dev password:** all six users share the bcrypt hash of `password123`; seed emails are `<username>@example.com`.
- **Spring Boot 4 needs `spring-boot-starter-liquibase`:** bare `liquibase-core` does not run the migrations on startup.
- **Unnamed constraints get Postgres default names:** only the constraints named in the changelogs have stable names.
- **`posts.idempotency_key` is `NOT NULL`:** post creation must always send the key.
