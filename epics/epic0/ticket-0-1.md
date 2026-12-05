# ticket-0-1 Maven multi-module skeleton

**Epic:** E0 Foundation · **Depends on:** none · **Next:** [ticket-0-2 Local infra](ticket-0-2.md)

## Goal
A buildable Maven multi-module project, one module per planned microservice, with the `app` module booting an empty Spring Boot application. No business logic, no infrastructure yet.

## Scope
- Parent `pom.xml` in `instagram-service/` (packaging `pom`), Java 21, Spring Boot 4 (via `spring-boot-starter-parent` or BOM import), shared `dependencyManagement` and plugin versions. Library versions are pinned from the Spring Boot 4 BOM; check compatibility (Liquibase, Hibernate, Testcontainers, Kafka client) while creating the parent pom.
- All modules are created inside `instagram-service/`.
- Modules, created with the dependency order from [design.md](../../design.md#repo-structure-small-version):

| Module | Packaging | Depends on |
|--------|-----------|------------|
| `common` | jar | none |
| `users` | jar | `common` |
| `media` | jar | `common`, `users` |
| `posts` | jar | `common`, `users`, `media` |
| `fanout` | jar | `common`, `users`, `posts` |
| `feed` | jar | `common`, `users`, `posts` |
| `app` | jar (Spring Boot, only bootable module) | all feature modules |
| `it` | jar | `app` (test scope only; nothing depends on it) |

- Base package `com.instagram`; each module uses `com.instagram.<module>`.
- Folder skeleton in each feature module (empty packages with a `package-info.java` or `.gitkeep`):
  ```
  controller/          (fanout: listener/ instead)
  service/
    helpers/
    impl/
  dao/
    entity/
    repository/
  dto/
  utilities/
  ```
- `app`: main class `InstagramApplication` that component-scans `com.instagram`; `spring-boot-starter-web` and `spring-boot-starter-actuator` only.
- Surefire configured for unit tests in all modules; Failsafe configured in `it` (no tests yet).
- Feature modules are plain libraries: no main class, no `spring-boot-maven-plugin` repackaging.

## Out of scope
- DB, Kafka, Redis, S3 dependencies and config (ticket-0-2).
- Liquibase (ticket-0-3).
- Testcontainers and any integration test (ticket-0-4).
- Security / JWT (ticket-1-1).

## Tasks
1. Create parent `pom.xml` with modules, Java 21 and Spring Boot 4 management.
2. Create the eight module directories with their `pom.xml` and the dependency graph above.
3. Create the package skeleton in `users`, `media`, `posts`, `fanout`, `feed`.
4. Add `InstagramApplication` in `app` and minimal `application.yml` (app name, port 8080).
5. Configure Surefire (all modules) and Failsafe (`it`).

## Acceptance criteria
- `mvn clean verify` succeeds from `instagram-service/` with no errors.
- `mvn -pl app spring-boot:run` starts the app without any database or broker running.
- `GET http://localhost:8080/actuator/health` returns `{"status":"UP"}`.
- Module dependency graph matches the table; no cycles (Maven would fail to build otherwise).
- Only `app` produces an executable jar.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- No tests are required for this ticket (no logic yet).

## Things to be aware of
- **"Boots without infrastructure" only held for this ticket:** from ticket-0-2 on, `app` needs the docker compose stack (at least Postgres) to start.
- **Only `app` is executable:** feature modules are plain libraries. Since ticket-0-4 the executable jar is `app-<version>-exec.jar`; the plain jar is what `it` compiles against.
- **Boundaries are enforced by Maven only:** it prevents dependency cycles, but nothing stops a module from importing another module's `dao` classes. The optional ArchUnit check from [design.md](../../design.md#repo-structure-small-version) was not part of this ticket.
- **Placeholder `package-info.java` files** keep the empty folders in the tree; they are removed as real classes arrive.
