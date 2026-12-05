# ticket-1-1 Register and login

**Epic:** E1 Users · **Depends on:** [ticket-0-4](../epic0/ticket-0-4.md) · **Next:** ticket-1-2 Users CRUD

## Goal
A user can register and log in, receives a JWT access token, and every other endpoint requires that token. This ticket also creates the shared RFC 7807 error handling.

## Scope
### Endpoints
As in [endpoints.md](../../endpoints.md#users).

| Method | Path | Success | Errors (problem+json) |
|--------|------|---------|-----------------------|
| POST | `/v1/auth/register` | `201` `{ userId, username }` | `400` validation, `409` username or email already taken |
| POST | `/v1/auth/login` | `200` `{ accessToken, expiresIn: 3600 }` | `400` validation, `401` bad credentials |

### Register rules
- `username`: pattern `^[a-z0-9._]{3,30}$`; stored lowercase (input is lowercased before validation).
- `email`: valid format, max 255; stored lowercase.
- `password`: minimum 8 characters, no other rules; stored as bcrypt hash.
- New user: random UUID, counters 0, `is_celebrity` false.
- Duplicate username or email → `409`. The database unique constraints are the source of truth (catch the violation, do not rely only on a prior lookup).

### Login rules
- Lookup by email (lowercased) and verify the bcrypt hash.
- Unknown email and wrong password return the **same** `401` body (no user enumeration).
- Token: JWT signed with HS256, claims `sub` = user id, `username`, `iat`, `exp` = now + 1 h. No refresh token.

### Security (in `app`)
- Spring Security, stateless, CSRF off, JWT validated on every request (Spring's resource-server support or a small custom filter, whichever is simpler on Spring Boot 4).
- Public: `POST /v1/auth/register`, `POST /v1/auth/login`, `GET /actuator/health`. Everything else requires a valid token.
- Missing or invalid token → `401` problem+json; authenticated but not allowed → `403` problem+json.
- Config: `app.security.jwt.secret` (env var, dev default in `application.yml`), `app.security.jwt.ttl` (`PT1H`).

### Shared pieces
- `common`: `AuthenticatedUser` (userId, username) so other modules can read the caller without depending on `users`; base exceptions (`NotFoundException`, `ConflictException`, `BadRequestException`, `UnauthorizedException`); one `@RestControllerAdvice` that maps them, validation errors, and unexpected errors to `application/problem+json`.
- `users`: `User` entity and `UserRepository` (table from ticket-0-3), `AuthController`, `AuthService` (interface) + impl, JWT issue/parse helper in `service/helpers`.

### Module layout (follows [design.md](../../design.md#repo-structure-small-version))
```
users/
  controller/AuthController
  service/AuthService, impl/AuthServiceImpl, helpers/JwtTokenService
  dao/entity/User, dao/repository/UserRepository
  dto/RegisterRequest, RegisterResponse, LoginRequest, LoginResponse
```

## Out of scope
- Profile endpoints (ticket-1-2).
- Refresh tokens, logout, password reset, email verification, rate limiting.
- Integration tests (ticket-1-3).

## Tasks
1. Add Spring Security, validation and the JWT library to the parent pom / `app` / `users`.
2. Create the exception types and the problem+json handler in `common`.
3. Create `User` entity, `UserRepository`, DTOs, `AuthService`, `AuthController`.
4. Implement register (validation, lowercase, bcrypt, unique-violation → `409`).
5. Implement login and `JwtTokenService`.
6. Add the `SecurityFilterChain` and entry points in `app`; expose the current caller as `AuthenticatedUser`.
7. Unit tests (below).

## Unit tests (module only, no Spring context, no infra)
- `AuthServiceImpl` register: hashes the password, lowercases username/email, duplicate username → conflict, duplicate email → conflict.
- `AuthServiceImpl` login: success returns a token; wrong password and unknown email throw the same exception.
- `JwtTokenService`: issued token parses back to the same user id and username; expired token rejected; tampered token rejected.
- Exception handler: each exception type maps to the right status and problem+json body.
- Request validation: bad username, bad email and short password are rejected.

## Acceptance criteria
- Register `POST /v1/auth/register` with new data returns `201`; the row exists in `users` with a bcrypt hash and zeroed counters.
- Registering the same username or the same email again returns `409` problem+json.
- Login as a seed user (`ann` / `password123`, using her email) returns `200` with a token whose `exp` is about 1 h ahead.
- Wrong password and unknown email both return the same `401` problem+json.
- Any other path (e.g. `GET /v1/users/me`) without a token returns `401` problem+json; with a valid token it passes the security layer (it may return `404` until ticket-1-2).
- `GET /actuator/health` still works without a token.
- Unit tests pass with `mvn test`.

## Definition of done
- Meets the acceptance criteria and was checked by hand against the running app (docker compose + `app`, using curl or an `.http` file).
- Unit tests in the module; the integration tests come in ticket-1-3.

## Implementation notes
- **Dependencies:** `spring-boot-starter-security` (and `-validation`) in `app`/`users`; password hashing uses `spring-security-crypto`'s `BCryptPasswordEncoder`; JWT uses `nimbus-jose-jwt` (not managed by the Boot BOM, pinned to 10.11 in the parent pom). The security chain uses a small custom filter (`JwtAuthenticationFilter` in `app`) that calls `JwtTokenService.parse`, instead of the OAuth2 resource-server stack, so token issue and parse live in one class. Test dependencies (`spring-boot-starter-test`) are declared once in the parent pom for every module.
- **Where things are:** `common`: `security/AuthenticatedUser`, `exception/*Exception`, `exception/GlobalExceptionHandler` (extends `ResponseEntityExceptionHandler`, so framework errors such as malformed JSON and unknown paths are problem+json too). `users`: layout as above. `app`: `config/SecurityConfig`, `JwtAuthenticationFilter`, `ProblemJsonSecurityHandlers`, plus the `PasswordEncoder` and `Clock` beans. The caller is the `AuthenticatedUser` principal (`@AuthenticationPrincipal AuthenticatedUser`).
- **Password max 72:** `password` is validated as 8 to 72 characters because bcrypt rejects longer input; the ticket only specified the minimum.
- **Register conflicts:** a lookup first gives a clear message (`Username already taken` / `Email already registered`); the unique constraint is still the source of truth, and a violation raised by `saveAndFlush` (race) is mapped to the same `409` using the constraint name.
- **Error bodies:** all problem+json bodies, including the 401/403 written by the security layer, have `title`, `status`, `detail`, `instance` and omit `type` (RFC 7807 treats it as `about:blank`); validation errors add an `errors` list of `{field, message}`.
- **Secret:** `app.security.jwt.secret` defaults to a dev value in `application.yml`, overridable with `JWT_SECRET`; startup fails if it is shorter than 32 bytes (HS256).
- `package-info.java` files were removed from the `users` folders that now have classes, and from `common` and `users/dao`, which now only contain subpackages.

### Verified by hand (docker compose + `app-0.0.1-SNAPSHOT-exec.jar`, curl)
- Register `Zed` / `Zed@Example.com` returns `201`; the row has lowercase username/email, a `$2a$` hash, counters 0 and `is_celebrity` false (row removed afterwards).
- Same username and same email again: `409` problem+json each. Invalid body: `400` with the `errors` list. Malformed JSON: `400` problem+json.
- Login as `ann@example.com` / `password123`: `200`, token with `alg` HS256, `sub` = ann's id, `username`, `iat`, and `exp` 3600 s ahead.
- Wrong password and unknown email return the identical `401` body.
- `GET /v1/users/me` without a token and with a garbage token: `401` problem+json; with a valid token it passes the security layer and returns `404` (no endpoint until ticket-1-2).
- `GET /actuator/health` without a token: `200`.
- `mvn clean verify`: 26 unit tests (common 6, users 20) and `AppBootsIT` pass.

## Things to be aware of
- **Login uses the email, not the username.**
- **Tokens cannot be revoked:** there is no refresh token, logout or blocklist, so a token stays valid until its 1 h expiry.
- **Registration reveals taken usernames and emails** (`409` with a clear message), unlike login, which hides whether an email exists.
- **Passwords are limited to 8 to 72 characters:** bcrypt rejects longer input.
- **The JWT secret has a dev default:** override it with `JWT_SECRET` anywhere real; startup fails if it is shorter than 32 bytes.
- **Custom JWT filter instead of the resource-server stack:** token issue and parse live in one class. `nimbus-jose-jwt` is not managed by the Boot BOM and is pinned in the parent pom.
