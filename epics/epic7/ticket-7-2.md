# ticket-7-2 API client and auth state

**Epic:** E7 FE Foundation · **Depends on:** [ticket-7-1](ticket-7-1.md), [ticket-1-1](../epic1/ticket-1-1.md) (JWT login and the security chain) · **Next:** ticket-8-1 Login and register pages

## Goal
Every FE page can call the backend through one typed client that sends the JWT, understands the backend's error format and sends the user back to the login page when the token is rejected. Login state lives in one place. Unauthenticated users cannot reach the app pages.

## Scope
### Dev proxy and backend CORS
- `vite.config.ts` proxies `/v1` to `http://localhost:8080` (the backend), so the browser talks to its own origin and the FE code uses relative paths such as `/v1/feed`.
- Backend (`app` module): a CORS configuration for `/v1/**` allowing the origin in `app.cors.allowed-origins` (default `http://localhost:5173`), methods `GET, POST, PATCH, DELETE, OPTIONS`, headers `Authorization`, `Content-Type`, `Idempotency-Key`. It is wired into Spring Security (a `CorsConfigurationSource` used by the chain), so preflight `OPTIONS` requests pass without a token. With the proxy the browser does not need CORS for API calls; the setting keeps direct calls to `http://localhost:8080` working.

### API client (`src/api/`)
- `apiFetch<T>(path, options)` plus small helpers `get`, `post`, `patch`, `del`: JSON in and out, `Authorization: Bearer <token>` added when a token exists, `Content-Type: application/json` when there is a body.
- Errors: a non-2xx response throws `ApiError { status, title, detail, errors? }`, parsed from the RFC 7807 body (`errors` is the list of `{ field, message }` the backend adds on validation failures). If the body is not JSON, `title` falls back to the HTTP status text. Network failures throw an `ApiError` with status `0`.
- `401` on any call except `/v1/auth/*`: the token is cleared and the user is sent to `/login`, remembering the page they were on.
- A `getErrorMessage(error)` helper turns any thrown value into text for the UI.
- Cancellation: helpers accept an `AbortSignal` so pages can abort in `useEffect` cleanups (React StrictMode runs effects twice in development).
- Types for the shared response shapes live in `src/api/types.ts` (user profile, author summary, post item, page with `nextCursor`), following [endpoints.md](../../endpoints.md).

### Auth state (`src/auth/`)
- `AuthContext` / `AuthProvider` / `useAuth()` exposing `token`, `userId`, `username`, `isAuthenticated`, `login(token)`, `logout()`.
- The token is kept in `localStorage` (key `instagram.token`), so a reload keeps the session. `userId` and `username` come from the JWT payload (`sub`, `username`); the FE only decodes it, it does not verify it.
- If the stored token is missing, malformed or past its `exp`, it is discarded on startup. There is no refresh token: after 1 hour the next call fails with `401` and the user logs in again.
- `RequireAuth` route wrapper around `/`, `/new` and `/users/...`: redirects to `/login` when not authenticated. `/login` and `/register` redirect to `/` when already authenticated (their content is ticket-8-1).
- NavBar: shown only when authenticated; **Logout** calls `logout()` and navigates to `/login`; **Profile** links to `/users/{userId}` using the id from the token (this settles the `/users/me` placeholder of ticket-7-1: no `/users/me` route is needed).

## Out of scope
- The login and register forms (ticket-8-1).
- Refresh tokens, "remember me", token storage in cookies.
- Any page content (E8, E9) and automated FE tests.

## Tasks
1. Proxy in `vite.config.ts`.
2. `apiFetch`, helpers, `ApiError`, shared types.
3. `AuthProvider`, `useAuth`, `RequireAuth`, redirect rules, NavBar wiring.
4. Backend: CORS configuration in `app` and the `app.cors.allowed-origins` property.
5. `CorsIT` in the `it` module (the only IT in this FE ticket, because it covers a backend change): a preflight with `Origin: http://localhost:5173` for a protected path returns `200` with `Access-Control-Allow-Origin` and no token required; a preflight from another origin is rejected.

## Acceptance criteria
Checked by hand with the stack and `app` running (the login page arrives in ticket-8-1, so a token is obtained with curl as `ann` and pasted into `localStorage` under `instagram.token`):
- Without a token, opening `/`, `/new` or `/users/<any id>` redirects to `/login`; `/login` and `/register` are reachable.
- With a valid token, the app pages open and the nav bar shows. Profile goes to `/users/<ann's id>`. A temporary call to `GET /v1/users/me` through the client (browser console or a throwaway button) returns ann's data through the proxy, with the `Authorization` header.
- A garbage token, or an expired one, is discarded on reload; an expired token that was accepted at startup but rejected by the server leads to a redirect to `/login`.
- A `404` from the backend (for example `GET /v1/users/<unknown id>`) surfaces as an `ApiError` with status 404 and the problem+json `title` and `detail`; a validation error carries the `errors` list.
- Logout clears `instagram.token`, goes to `/login`, and the app pages are blocked again; the browser back button does not show an app page.
- With the backend stopped, a call fails with an `ApiError` of status `0` and the page shows an error instead of a blank screen.
- `CorsIT` passes with `mvn verify`; `npm run build` and `npm run lint` pass; the console shows no errors.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- No automated FE tests; the backend CORS change is covered by `CorsIT`.

## Things to be aware of
- **The token sits in `localStorage`:** any script on the page can read it (an XSS bug would expose it). Accepted for this small learning project; cookies or in-memory storage are the alternatives.
- **The FE decodes the JWT without verifying it:** it only reads `sub`, `username` and `exp` for display and routing. The server is the only authority.
- **No refresh:** a session ends after 1 hour, in the middle of whatever the user is doing (for example filling in a post).
- **CORS only matters for direct calls:** with the Vite proxy the browser makes same-origin requests. The pre-signed S3 upload in ticket-9-1 is the one real cross-origin call, and it depends on the bucket CORS rule from ticket-3-1, not on this ticket's backend CORS.
- **Preflight and Spring Security:** if the CORS configuration is not part of the security chain, preflight requests get `401` before CORS runs; that is what `CorsIT` guards against.
- **StrictMode runs effects twice in development:** use `AbortController` in data-loading effects so duplicate requests do not cause flicker or stale state.
- **Port 5173 is shared configuration** with the bucket CORS rule (ticket-3-1) and the default of `app.cors.allowed-origins`.

## Implementation notes (in progress)
- **Backend:** `SecurityConfig` has a `CorsConfigurationSource` bean for `/v1/**` (origins from `app.cors.allowed-origins`, env `CORS_ALLOWED_ORIGINS`, default `http://localhost:5173`; methods `GET, POST, PATCH, DELETE, OPTIONS`; headers `Authorization`, `Content-Type`, `Idempotency-Key`) and `.cors(Customizer.withDefaults())` as the first step of the chain, so preflight requests are answered before authentication.
- **`CorsIT` (4 tests):** preflight from `http://localhost:5173` for `GET /v1/feed` returns `200` with `Access-Control-Allow-Origin` and allows `authorization`, without a token; a `POST /v1/posts` preflight with `idempotency-key` passes; a preflight from another origin is `403` with no allow-origin header; a normal request without a token is still `401`. With `.cors(...)` commented out, 3 of the 4 fail.
- **Proxy:** `/v1` to `http://localhost:8080` in `vite.config.ts`.
- **`src/api/`:** `client.ts` (`apiFetch`, `get`, `post`, `patch`, `del`, `setUnauthorizedHandler`), `ApiError.ts` (`ApiError`, `isAbortError`, `getErrorMessage`), `types.ts`. `post` sends `{}` when there is no body (the follow endpoint expects JSON). `204` returns `undefined`. Aborted requests rethrow the browser's `AbortError` (not an `ApiError`) so pages can ignore them with `isAbortError`.
- **`src/auth/`:** `tokenStorage.ts` (the only place that touches `localStorage`), `jwt.ts` (decode without verifying, `isUsable` checks the claims and `exp`), `AuthContext.ts`, `AuthProvider.tsx`, `useAuth.ts`, `RequireAuth.tsx`, `PublicOnly.tsx`. The context, provider and hook are in separate files so each file exports only components or only non-components.
- **401 handling:** the client calls a handler registered by `AuthProvider`, which clears the token. `RequireAuth` then redirects to `/login` with the current location in the router state (`from`), so ticket-8-1 can send the user back after login. Calls under `/v1/auth/` never trigger it (a wrong password is a normal `401` for the login form). `login(token)` throws if the token is unusable.
- **Navigation:** `NavBar` is only rendered inside `RequireAuth`; Profile links to `/users/{userId}` from the token and Logout clears the token and navigates to `/login`. `/users/me` is no longer used. `/login` and `/register` redirect to `/` when signed in (`PublicOnly`). The not-found page is public.
- **`ErrorMessage` component** shows a thrown value with `getErrorMessage`, for pages to use.
- **Deviation, backend down:** through the Vite proxy a stopped backend answers `502 Bad Gateway` with a plain-text body, not a network failure. A gateway status (`502`, `503`, `504`) with a non-JSON body is therefore turned into the same `ApiError` as a real network failure (status `0`, "Could not reach the server"). A `5xx` that carries a problem+json body keeps its status.

### Verified by hand (compose stack, `app` jar, Vite dev server, headless Chrome driven over the DevTools protocol; `FeedPage` was temporarily changed to call `GET /v1/users/me` and show the result or the error, and restored afterwards)
- No token: `/`, `/new` and `/users/abc` end up on `/login`; `/login` and `/register` open.
- Valid token (ann's, obtained with curl): the app pages open with the nav bar, Profile links to `/users/00000000-0000-4000-8000-000000000001`, `/login` redirects to `/`, and the temporary feed call returned ann's profile through the proxy with the `Authorization` header on the request.
- A garbage token and an expired one are removed from `localStorage` on load and lead to `/login`. A token with a bad signature (accepted at startup because it decodes and has not expired) leads to `/login` after the first call gets `401`, the token is cleared, and the router state remembers the page (`from.pathname` was `/`).
- Errors: an unknown user gave an `ApiError` with status 404, title "Not Found" and the backend's `detail`; a bad register body gave status 400 with `errors` listing `password`, `email` and `username`; a wrong password at `/v1/auth/login` gave 401 and did not sign the user out.
- Logout cleared `instagram.token`, went to `/login`, and after the browser back action the app stayed on `/login`; opening `/new` anonymously redirects again.
- Backend stopped: the page showed "Could not reach the server" (role `alert`), and the client threw an `ApiError` with status `0`. A direct call to an unreachable address also gave status `0`.
- `npm run build` and `npm run lint` pass; `mvn clean verify` passes including `CorsIT`.
- The console showed no errors from the app code. The browser logs its own "Failed to load resource" line for each deliberate `4xx` response of the checks above; those are expected.
- Not checked: that a request from a *different* page than `/` is remembered (only `/` was tested), and a real login form (ticket-8-1); I did not look at the pages visually.
