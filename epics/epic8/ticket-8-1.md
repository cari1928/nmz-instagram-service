# ticket-8-1 Login and register pages

**Epic:** E8 FE Users and Follows · **Depends on:** [ticket-7-2](../epic7/ticket-7-2.md) (API client, auth state), [ticket-1-1](../epic1/ticket-1-1.md) (auth endpoints) · **Next:** ticket-8-2 Profile page

## Goal
A user can create an account and log in from the browser; the seed users work too. After logging in the app pages open.

## Scope
### Login page (`/login`)
- Form: **email** and **password**; submit calls `POST /v1/auth/login` and passes the returned `accessToken` to `login(token)` from the auth context.
- On success, go back to the page the user came from (the location saved by the `401` redirect or the route guard), otherwise `/`.
- Errors: `401` shows one generic message ("Invalid email or password", the backend does not say which); other errors show the problem `detail`.
- Link to `/register`.
- **Dev hint** (only when `import.meta.env.DEV`): a small box listing the seed users (`ann@example.com`, `bob@example.com`, `cara@example.com`, `dan@example.com`, `eve@example.com`, `finn@example.com`, all with `password123`), so the flow can be tried without typing.

### Register page (`/register`)
- Form: **username**, **email**, **password** (and a "show password" toggle on both pages is optional). Submit calls `POST /v1/auth/register`.
- Client-side checks that mirror the backend, shown before sending: username lowercased and matching `^[a-z0-9._]{3,30}$`; a valid email; password 8 to 72 characters.
- On `201`, log in automatically with the same email and password (`POST /v1/auth/login`), then go to `/`. The register response contains no token, which is why the second call is needed.
- Errors: `409` shows the backend message ("Username already taken" / "Email already registered"); a `400` with an `errors` list puts each message next to its field; any other error shows the `detail` above the form.
- Link to `/login`.

### Behavior shared by both pages
- The submit button is disabled and shows a pending state while the request runs, so the form cannot be sent twice.
- Inputs use the right `type` and `autocomplete` attributes (`email`, `username`, `current-password`, `new-password`) and visible labels.
- Already authenticated users are redirected to `/` (the rule from ticket-7-2).
- No nav bar on these pages (set up in ticket-7-1).

## Out of scope
- Password reset, email verification, social login, "remember me", changing the password.
- The profile page (ticket-8-2).

## Tasks
1. `LoginPage` with the form, error handling and redirect-back.
2. `RegisterPage` with client-side checks, field errors, automatic login.
3. Shared small form pieces (field with label and error text, submit button with pending state) and CSS.
4. The dev-only seed users hint.

## Acceptance criteria
Checked by hand against the running stack and `app`:
- Logging in as `ann@example.com` / `password123` opens the feed page (`/`) with the nav bar; reloading keeps the session; Logout returns to `/login`.
- A wrong password and an unknown email both show the same generic message; no token is stored.
- Opening `/new` while logged out redirects to `/login`, and after logging in the app returns to `/new`.
- Registering a new user (for example `zed`, `zed@example.com`, `longenough1`) logs in immediately and lands on `/`; the same username again shows "Username already taken", and the same email again shows "Email already registered".
- Typing `Zed` as the username works (lowercased); `ab`, an invalid email and a 7-character password are rejected before any request is sent; a server-side `400` shows its messages next to the fields.
- Double-clicking submit sends one request.
- The dev hint is visible with `npm run dev` and absent in the output of `npm run build` (check by serving the built bundle).
- `npm run build` and `npm run lint` pass; the console shows no errors.

## Definition of done
- Meets the acceptance criteria and was checked by hand; test users created while trying it are removed (or the dev database is reset).
- No automated FE tests.

## Things to be aware of
- **The seed hint exposes the dev password on screen,** so it must stay behind `import.meta.env.DEV`.
- **Registration tells you whether a username or email is taken:** the backend returns `409` with a clear message, unlike login, which hides it. That is a backend choice from ticket-1-1.
- **The FE validation is a convenience, not the rule:** the backend validates again and its answer wins (for example the 72-character password limit comes from bcrypt).
- **The token goes to `localStorage`** through `login(token)`; see the notes in ticket-7-2.
- **Registered test users stay in the database** until the dev data is reset (`docker compose down -v`, or the reset used by the integration tests).

## Implementation notes (in progress)
- **Pages:** `LoginPage` and `RegisterPage` in `src/pages`, plus `FormField` (label, input, error text, `aria-invalid`), `SubmitButton` (disabled with a pending text) and `DevSeedHint` in `src/components`. The hint lists the six seed users as buttons that fill the form, and is rendered only when `import.meta.env.DEV` is true.
- **Redirect back:** the pages only call `login(token)`. `PublicOnly` (ticket-7-2) now reads the `from` location saved by `RequireAuth` and navigates there, or to `/`; this avoids two competing navigations right after login.
- **Double submit:** a `useRef` flag blocks a second submit in the same tick (state alone updates one render too late); the button is also disabled while pending.
- **Login errors:** a `401` always shows "Invalid email or password"; any other error shows the problem `detail`.
- **Register:** the username is lowercased as it is typed; client checks mirror the backend (username `^[a-z0-9._]{3,30}$`, simple email pattern, password 8 to 72) and block the request. A `400` with `errors` puts each message under its field (fields the form does not have are shown above it); `409` shows the backend message above the form. After `201` it logs in with the same credentials; if that second call fails, the page says the account was created and points to the login page.
- No show-password toggle (optional in the ticket).

### Verified by hand (compose stack, `app` jar, Vite dev server, headless Chrome driven over the DevTools protocol)
- Login as `ann@example.com` through the dev hint: lands on `/` with the nav bar, the session survives a reload, Logout returns to `/login`.
- Wrong password and unknown email show the same "Invalid email or password"; no token is stored.
- `/new` while logged out goes to `/login`; after logging in the app is on `/new`.
- Registering `Zed` / `zed@example.com` / `longenough1`: the username field showed `zed`, one register and one login request were sent, the user landed on `/` with a token. The same username showed "Username already taken", the same email "Email already registered".
- `ab`, `not-an-email` and a 7-character password were each rejected with a message under their field and zero requests were sent. `a..b@example.com` passes the client check and the backend's `400` ("must be a well-formed email address") appeared under the email field.
- A double click on submit sent one login request.
- The dev hint is visible in `npm run dev`; the built bundle contains neither `password123` nor "Dev seed".
- `npm run build` and `npm run lint` pass; no console errors from the app (only the browser's own lines for the deliberate `4xx` responses).
- The test users `zed`, `zed2` and `okname` were deleted from the database afterwards.
- Not checked: the "account created but login failed" path, and the pages visually (DOM only).
