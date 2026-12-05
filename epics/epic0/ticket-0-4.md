# ticket-0-4 IT module setup

**Epic:** E0 Foundation · **Depends on:** [ticket-0-3](ticket-0-3.md) · **Next:** [ticket-1-1 Register and login](../epic1/ticket-1-1.md)

## Goal
The `it` module can boot the whole application against real Postgres, Kafka, Redis and an S3 store started by Testcontainers, and a smoke test proves it. Every later IT ticket builds on this base. No feature tests yet.

## Scope
### `it` module setup
- Test-scoped dependencies in `it/pom.xml`: `app`, `spring-boot-starter-test`, Testcontainers (JUnit 5, PostgreSQL, Kafka, LocalStack), Awaitility (for the async flows in later tickets).
- **Failsafe** runs `**/*IT.java` in the `verify` phase; **Surefire** does not pick them up. So `mvn test` stays fast and never starts containers, and `mvn verify` runs the ITs.
- Versions come from the Spring Boot BOM where managed, otherwise pinned in the parent pom.

### Base class `AbstractIT`
- `@SpringBootTest(classes = InstagramApplication.class, webEnvironment = RANDOM_PORT)`.
- **Shared containers**: started once per test run (static, singleton pattern) and reused by every IT class, to keep the run fast.

| Container | Wiring |
|-----------|--------|
| PostgreSQL | `@ServiceConnection` (or `@DynamicPropertySource` if needed) |
| Redis | generic container + `@ServiceConnection(name = "redis")` |
| Kafka | `@ServiceConnection`; topic `post-published` (3 partitions) created through the Kafka admin client at startup |
| LocalStack (S3 only) | `@DynamicPropertySource` sets `app.s3.endpoint`, credentials and region; bucket `media` and its policy created through the S3 client at startup (same layout as `localstack/init-s3.sh`) |

- Image tags match the ones pinned in `docker-compose.yml` (ticket-0-2), kept in one constants class so they do not drift.
- Liquibase runs on startup with context `dev`, so the seed users and follows are present.
- The ITs use random ports and their own containers: the docker compose stack does **not** need to be running (and can be, without conflict).

### Helpers
- `SeedUsers`: constants for the 6 seed users (name, fixed UUID from ticket-0-3, password `password123`).
- `TestDataReset`: restores the database and Redis to the seed state between tests: deletes non-seed rows in `outbox_events`, `posts`, `media`, `follows`, `users`, resets counters, and flushes Redis. Feature IT tickets call it in `@BeforeEach` or `@AfterEach`.
- An HTTP test client bound to the random port (the client type Spring Boot 4 provides for `RANDOM_PORT` tests).

### Smoke test `AppBootsIT`
- Application context starts.
- `GET /actuator/health` returns `UP`.
- `DATABASECHANGELOG` has rows; the five tables exist.
- 6 seed users and 6 follows exist, with the expected counters.
- Topic `post-published` exists with 3 partitions.
- Redis responds to a ping (write and read a key).
- Bucket `media` exists; a pre-signed PUT URL from the app's `S3Presigner` can upload an object.

## Out of scope
- Feature ITs (each epic ends with its own IT ticket).
- Authentication helpers such as "login as ann" (added in ticket-1-3 when auth exists).
- CI pipeline configuration.

## Tasks
1. Create `it/pom.xml` dependencies and the Failsafe/Surefire configuration.
2. Write `AbstractIT` with the four shared containers and their wiring.
3. Add the topic and bucket bootstrap to the base class.
4. Add `SeedUsers` and `TestDataReset`.
5. Write `AppBootsIT` with the checks above.
6. Short note on prerequisites (Docker running) and the commands (`mvn verify`).

## Acceptance criteria
- `mvn verify` from `instagram-service/` passes, with Docker running and the compose stack **stopped**.
- `mvn test` runs only unit tests and starts no containers.
- Containers start once per run, not once per test class (check the logs).
- `TestDataReset` returns the database and Redis to the seed state: create a throwaway row and a Redis key, reset, and both are gone while the seed rows remain.
- If Docker is not available, the ITs fail fast with a clear message instead of hanging.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- The smoke test is the automated test for this ticket; no unit tests (there is no logic beyond test setup).

## Implementation notes
- **Boot 4 starters:** `app` now depends on `spring-boot-starter-kafka` instead of bare `spring-kafka` (a gap from ticket-0-2). In Spring Boot 4 the Kafka auto-configuration and its Testcontainers `@ServiceConnection` support live in the `spring-boot-kafka` module, which only the starter brings; without it `spring.kafka.*` was not applied and the IT could not wire the Kafka container.
- **`app` jar classifier:** the Spring Boot plugin in `app` now uses `<classifier>exec</classifier>`. The plain `app-<version>.jar` stays the main artifact so `it` can compile against its classes; the executable jar is `app-<version>-exec.jar` (still the only executable one). `mvn -pl app spring-boot:run` is unaffected.
- **Dependencies in `it`:** `spring-boot-starter-test`, `spring-boot-resttestclient`, `spring-boot-testcontainers`, Testcontainers 2.x (`testcontainers-junit-jupiter`, `-postgresql`, `-kafka`, `-localstack`; version 2.0.5 from the Boot BOM), Awaitility. HTTP client: `RestTestClient` via `@AutoConfigureRestTestClient`.
- **Containers:** `SharedContainers` (static singletons started in a static initializer, imported with `@ImportTestcontainers`) holds Postgres, Redis, Kafka and LocalStack; it also creates the `post-published` topic (3 partitions) and the `media` bucket + renditions policy. Image tags live in `ContainerImages`.
- **Rancher Desktop:** Ryuk (Testcontainers' reaper) timed out because it bind-mounts the host socket path (`~/.rd/docker.sock`), which does not exist in the VM. Failsafe sets `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` in `it/pom.xml`, the standard path inside Docker/Rancher VMs, so nobody has to export it.
- **`TestDataReset`** is a `@Component` in the `it` test sources (picked up by `app`'s `com.instagram` scan): deletes outbox/posts/media, clears avatars, restores the 6 seed follows, deletes non-seed users, restores seed users' names/bio/counters and flushes Redis.
- `it/.../package-info.java` was removed now that the package has real classes.

### Verified by hand
- `mvn clean verify` with the compose stack stopped: `AppBootsIT` 7/7 pass (health, schema, seed + counters, Kafka topic with 3 partitions, Redis write/read, pre-signed PUT upload read back from the bucket, reset restores seed state).
- `mvn test`: no tests in `it`, no containers started.
- Containers start once per run: with a temporary second IT class (removed afterwards) the logs show a single "Creating container" per image and the second class reused the cached context.
- No Docker (`DOCKER_HOST=unix:///nonexistent/docker.sock`): fails in about 5 s with "Could not find a valid Docker environment for Testcontainers" instead of hanging.

## Things to be aware of
- **Docker is required:** the ITs fail fast (about 5 s) with a clear message when no Docker environment is found.
- **Rancher Desktop workaround:** Failsafe sets `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` in `it/pom.xml` because Ryuk (the Testcontainers reaper) timed out on the host socket path. Other Docker setups should be unaffected, but this is the first place to look if containers fail to start.
- **Containers are shared singletons:** every IT class reuses them, so tests share state and rely on `TestDataReset`. A new table, new seed data or a new Redis key pattern means updating `TestDataReset`.
- **Testcontainers 2.x:** artifact names and the Spring Boot 4 integration differ from older tutorials; versions come from the Boot BOM.
- **The `it` module compiles against the plain `app` jar:** that is why the executable jar has the `exec` classifier.
