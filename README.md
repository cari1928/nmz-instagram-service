# Instagram (small working version)

A small Instagram built with a backend focus. The scenario: **B follows A, A posts a picture, and it ends up in B's feed.**

It runs in four phases: A uploads media, A creates the post, the server fans the post out to A's followers, and B reads their feed.

## Index
- [Stack](#stack)
- [Repository layout](#repository-layout)
- [Run it locally](#run-it-locally)
- [Try the scenario](#try-the-scenario)
- [Tests](#tests)
- [Documentation](#documentation)
- [Scope and limits](#scope-and-limits)

## Stack
- **Backend:** Java 21, Spring Boot 4, Maven multi-module, Liquibase.
- **Data:** PostgreSQL, Redis (cache and feeds), Kafka (post events), S3 through LocalStack.
- **Frontend:** React + TypeScript with Vite, plain CSS, `react-router`.
- **Tests:** JUnit, Testcontainers. The FE has no automated tests.

## Repository layout
```
instagram-service/   Maven multi-module backend: common, users, media, posts, fanout, feed, app, it
instagram-ui/        React + TypeScript frontend (not part of the Maven build)
epics/               one folder per epic, one file per ticket (ticket-N-M.md)
design.md            requirements, architecture, sequence diagrams
endpoints.md         every endpoint with request and response
data-model.md        ERD, tables, seed data, Redis keys
epics.md             epic map, resolved questions, ticket plan
RESULTS.md           how we worked and the final results
```
Feature modules hold unit tests only. All integration tests live in `it`.

## Run it locally
Requirements: Java 21, Maven, Node 24 and Docker.

1. **Infrastructure** (Postgres 5432, Redis 6379, Kafka 9092, LocalStack S3 4566):
   ```
   cd instagram-service
   docker compose up -d
   ```
   If port 5432 is taken, set `POSTGRES_PORT` and pass the matching `DB_URL` to the app.
2. **Backend** on port 8080 (Liquibase creates the schema and the seed users on start):
   ```
   cd instagram-service
   mvn -DskipTests package
   java -jar app/target/app-0.0.1-SNAPSHOT-exec.jar
   ```
   Settings come from environment variables with local defaults (`DB_URL`, `DB_USER`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PORT`, `KAFKA_BOOTSTRAP_SERVERS`). See `app/src/main/resources/application.yml`.
3. **Frontend** on port 5173 (proxies `/v1` to the backend):
   ```
   cd instagram-ui
   npm install
   npm run dev
   ```
   The port is fixed because the S3 bucket CORS rule and the backend CORS setting use it.

## Try the scenario
Seed users: `ann`, `bob`, `cara`, `dan`, `eve`, `finn`. Login is by email, `<username>@example.com`, password `password123`. Seed follows: bob, cara, dan and finn follow ann; ann follows bob; bob follows cara.

1. Open http://localhost:5173 and log in as `ann@example.com`.
2. **New post:** pick a JPEG or PNG, add a caption, and post.
3. Log out and log in as `bob@example.com`. The post is at the top of the feed within a second or two.
4. Open ann's profile and unfollow her. After a refresh, her posts are gone from bob's feed.
5. `eve` follows nobody, so her feed is empty.

The login page lists the seed users in development mode.

## Tests
From `instagram-service/`:
```
mvn test      # unit tests only, no containers
mvn verify    # unit and integration tests, needs Docker
```
Integration tests start their own containers (Postgres, Redis, Kafka, LocalStack), so they do not need the compose stack. Last run: 306 tests, 0 failures (see [RESULTS.md](RESULTS.md)).

Frontend checks: `npm run build` and `npm run lint` in `instagram-ui/`.

## Documentation
Start with [design.md](design.md) for the architecture, then [endpoints.md](endpoints.md) and [data-model.md](data-model.md). [epics.md](epics.md) links every epic and ticket; each ticket file ends with a "Things to be aware of" section. [RESULTS.md](RESULTS.md) summarizes the process and the outcome.

## Scope and limits
- Posts reach followers by fan-out on write. The design keeps the large-scale hybrid plan (pull for celebrities) as a note, but it is not built.
- Eventual consistency: a post reaches feeds a second or two after it is created.
- Avatars, likes, comments, ranking, refresh tokens and a dead-letter queue are not built.
- LocalStack does not enforce bucket policies locally.
- If Redis is down, the feed returns `503`; there is no database fallback.
