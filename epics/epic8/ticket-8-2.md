# ticket-8-2 Profile page

**Epic:** E8 FE Users and Follows · **Depends on:** [ticket-8-1](ticket-8-1.md) (login), [ticket-1-2](../epic1/ticket-1-2.md) (profile endpoints) · **Next:** ticket-8-3 Follow / unfollow and lists

## Goal
Any user's profile can be opened at `/users/:userId`, and the logged-in user can edit their own name and bio.

## Scope
### View a profile (`/users/:userId`)
- Loads the profile with `GET /v1/users/{userId}`. When `:userId` equals the logged-in user's id (from the token), it loads `GET /v1/users/me` instead, which also returns the `email`.
- Shows: avatar placeholder (a circle with the first letter of the username, since `avatarUrl` is always `null`), `@username`, full name, bio, and the **followers** and **following** counts. The counts are plain text here; ticket-8-3 turns them into links.
- States: loading, `404` ("User not found"), `400` for a malformed id ("Invalid user id"), and any other error with a retry button.
- An empty area under the header is reserved for the user's posts (ticket-9-3).
- The nav bar's **Profile** link already goes to the logged-in user's own page (ticket-7-2).

### Edit own profile
- Only on the logged-in user's own profile: an **Edit profile** button opens a form with **full name** (max 100) and **bio** (max 150), prefilled, with character counters.
- Save calls `PATCH /v1/users/me` with only the fields that changed. An empty string clears a field. The page then shows the returned profile.
- Errors: `400` with an `errors` list is shown next to the fields; others above the form. Cancel discards the edits.
- Not editable here: username, email, password, avatar (avatars are not in the small version).

## Out of scope
- Follow button and the followers / following lists (ticket-8-3).
- The posts list (ticket-9-3), avatars, changing username, email or password.

## Tasks
1. `ProfilePage`: load, states, own-profile detection, header with counts.
2. `EditProfileForm` with counters, change detection and field errors.
3. Avatar placeholder component and basic CSS.

## Acceptance criteria
Checked by hand against the running stack and `app`, logged in as `ann`:
- `/users/<ann's id>` shows `@ann`, her full name and bio, 4 followers and 1 following (the seed values), and the Edit button; her `email` is not displayed on other users' pages.
- `/users/<bob's id>` shows his profile without an Edit button.
- Editing the bio to "hello" and saving shows it immediately and after a reload; clearing the bio with an empty value shows no bio; a 151-character bio is blocked by the counter or by the backend `400` message.
- An unknown id (a valid UUID that does not exist) shows "User not found"; `/users/abc` shows "Invalid user id".
- Switching between two profiles with the nav links and the back button shows the right data each time, with no stale data from the previous profile.
- `npm run build` and `npm run lint` pass; the console shows no errors.

## Definition of done
- Meets the acceptance criteria and was checked by hand; edited seed data is restored afterwards.
- No automated FE tests.

## Things to be aware of
- **Counters can lag:** other users' profiles come from a Redis cache (10 minutes) that the backend evicts when follows change, but a count can still look stale if something changes the data behind the cache.
- **Own profile uses a different endpoint:** `/v1/users/me` is never cached and includes `email`; keep the two responses' types separate so `email` is never assumed on someone else's profile.
- **Reset the page state when `:userId` changes,** not only on first mount; React reuses the component between profiles. Cancel in-flight requests when navigating (StrictMode also runs effects twice in development).
- **`avatarUrl` is always `null`:** the placeholder is the only avatar; do not build upload UI for it.
- **Edit sends only changed fields,** because the backend treats an omitted or `null` field as "unchanged" and an empty string as "clear".

## Implementation notes (in progress)
- **Page structure:** `ProfilePage` only reads `:userId` and renders `ProfileContent` with `key={userId}`, so switching profiles remounts it: state, the edit form and any in-flight request (cancelled by the effect cleanup) are dropped, and no data from the previous profile is shown. Own profile is detected by comparing the id with the one in the token and then uses `GET /v1/users/me`; other profiles use `GET /v1/users/{id}`. The two responses have separate types (`MyProfile` has `email`, `UserProfile` has `isFollowedByMe`) and the page never displays the email.
- **States:** loading text, `404` "User not found", `400` "Invalid user id", other errors with the message and a **Retry** button.
- **`EditProfileForm`:** full name (max 100) and bio (max 150, a textarea) with `n/max` counters; over the limit the counter turns red and Save is disabled ("Too long"), so no request is sent. Save sends only changed fields (`''` clears), a form with no change just closes, server `400` `errors` are shown next to their fields and other errors above the form. Cancel discards. The page shows the profile returned by the `PATCH`.
- **New components:** `Avatar` (circle with the first letter), `TextAreaField`; `FormField` gained a `hint` line for the counters.
- The area under the header is an empty `div.profile-posts` reserved for ticket-9-3. The counts are plain text ("1 followers" is not pluralised).

### Verified by hand (compose stack, `app` jar, Vite dev server, headless Chrome, logged in as `ann`)
- `/users/<ann>`: `@ann`, "Ann", 4 followers, 1 following, the Edit button, and no email anywhere on the page. `/users/<bob>`: `@bob`, "Bob", 1 follower, 2 following, no Edit button.
- The form opens prefilled; Cancel discards typed text. Saving the bio "hello" sent one `PATCH` and showed it immediately and after a reload; saving an empty bio removed it from the page. Saving a full name change worked; Save with no change sent no request and closed the form.
- A 151-character bio showed `151/150` and disabled Save. The backend's own answer to the same call (made through the client) is a `400` with `errors: [{ field: "bio", message: "size must be between 0 and 150" }]`; the page maps `errors` to fields, but I did not see that message rendered, because the client check blocks the request first.
- An unknown valid UUID shows "User not found"; `/users/abc` shows "Invalid user id".
- Navigating ann to bob to ann by history changes and then back showed the right profile each time, with no stale name.
- `npm run build` and `npm run lint` pass; no console errors from the app.
- Ann's seed values (full name "Ann", bio empty) and Redis were restored afterwards.
- Not checked: the Retry button path (no way to force a non-404 error here without stopping the backend), the pages visually (DOM only).
