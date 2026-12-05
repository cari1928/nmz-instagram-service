# ticket-8-3 Follow / unfollow and lists

**Epic:** E8 FE Users and Follows · **Depends on:** [ticket-8-2](ticket-8-2.md), [ticket-2-1](../epic2/ticket-2-1.md), [ticket-2-2](../epic2/ticket-2-2.md), [ticket-2-3](../epic2/ticket-2-3.md) · **Next:** E9 FE Posts and Feed

## Goal
From a profile, the logged-in user can follow or unfollow that user, and can browse the user's followers and following lists.

## Scope
### Follow button (on the profile page)
- Shown on other users' profiles, never on your own. Label **Follow** or **Unfollow** from `isFollowedByMe`.
- Click calls `POST /v1/users/{id}/follow` or `DELETE /v1/users/{id}/follow`; while the request runs the button is disabled with a pending state.
- On `200`, the profile is **reloaded** (`GET /v1/users/{id}`), so the button and the follower count come from the server instead of a local guess. The backend evicts the cached profile on every real change.
- Errors (for example `404`) are shown next to the button; the button state does not change on failure.

### Followers and following lists
- Routes `/users/:userId/followers` and `/users/:userId/following`, inside the layout and guarded like the other app pages.
- The follower and following counts on the profile become links to them.
- Each entry shows the avatar placeholder and `@username`, linking to that profile. Order is newest follow first, as returned.
- **Load more** button using `nextCursor` (hidden when `nextCursor` is `null`); the page size is the backend default of 20. For trying paging with few users, a `?limit=` query parameter on the page URL is passed through to the API (a dev convenience, capped by the backend at 50).
- States: loading, empty ("No followers yet" / "Not following anyone"), `404` unknown user, other errors with a retry button. The page title says whose list it is, with a link back to the profile.

## Out of scope
- Follow requests, private accounts, removing followers, suggested users.
- A follow button inside the lists.
- Following from the feed.

## Tasks
1. `FollowButton` with pending and error states; reload of the profile after success.
2. `FollowListPage` used for both routes, with Load more and the `limit` passthrough.
3. Turn the profile counts into links; add the two routes.

## Acceptance criteria
Checked by hand against the running stack and `app`, with the seed data:
- Logged in as `eve`, on ann's profile the button says **Follow**; clicking it changes it to **Unfollow** and the follower count from 4 to 5; after a reload it is still **Unfollow**. Clicking again returns it to **Follow** and 4.
- Eve sees no button on her own profile.
- Ann's followers page lists bob, cara, dan and finn (and eve after she follows), with the newest follow first; each entry opens that user's profile.
- Bob's following page lists ann and cara; eve's following page shows the empty message.
- With `?limit=2` on ann's followers page, the first page shows 2 users and **Load more** appends the next 2 without repeating anyone; the button disappears after the last page.
- An unknown user id shows the not-found state; clicking Follow twice quickly sends one request.
- `npm run build` and `npm run lint` pass; the console shows no errors.

## Definition of done
- Meets the acceptance criteria and was checked by hand; seed data is restored afterwards.
- No automated FE tests.

## Things to be aware of
- **The count after follow comes from a reload, not arithmetic:** another user may have followed at the same time, and the server value is the one to show.
- **A cached profile can be stale for up to 10 minutes** if a change bypasses the backend's eviction (for example edits made directly in the database during testing).
- **Following does not change the feed immediately:** only posts published after the follow reach the new follower, and fan-out is asynchronous. The follower does not get the followee's older posts.
- **Unfollowing does not remove already-delivered posts from Redis,** but the feed read hides posts from authors you no longer follow (ticket-6-1).
- **List order ties:** the seed follows most likely share one timestamp, so their order among themselves is by user id, not by time.
- **Reset list state when the route changes:** the same component serves both `followers` and `following`, so switching between them or between users must clear the old entries and cursor.

## Implementation notes (in progress)
- **`FollowButton`** (`src/components`): Follow or Unfollow from `isFollowedByMe`, `POST` or `DELETE /v1/users/{id}/follow`, disabled while pending (plus a `useRef` guard against a second click in the same tick). After a `200` it calls `onChanged`, which makes `ProfilePage` reload `GET /v1/users/{id}`, so the label and the follower count always come from the server. Errors are shown next to the button and the label does not change on failure. It is rendered only on other users' profiles.
- **Count links:** the follower and following counts on the profile link to `/users/:userId/followers` and `/following`.
- **`FollowListPage`** serves both routes (inside the layout and the `RequireAuth` guard). It is keyed by user, kind and `limit`, so switching between lists or users drops the old entries and cursor. It loads `GET /v1/users/{id}` (for the title and the `404`) together with the first page of the list, passes the `?limit=` query parameter of the page through to the API, and **Load more** appends the next page using `nextCursor` (hidden when it is `null`). States: loading, empty text per list ("No followers yet" / "Not following anyone"), `404` "User not found", `400` "Invalid user id", other errors with Retry; a failed Load more shows its error under the list. The title is "Followers of @name" / "Following of @name" with a "Back to profile" link; each entry (avatar and `@username`) links to that profile.

### Verified by hand (compose stack, `app` jar, Vite dev server, headless Chrome, logged in as `eve`)
- On ann's profile the button said Follow with 4 followers; clicking it showed Unfollow and 5 followers, a reload kept Unfollow and 5, clicking again gave Follow and 4. Eve's own profile shows Edit profile and no follow button.
- A double click on Follow sent one `POST /follow` and ended on Unfollow with 5.
- Ann's followers page, with eve following, listed eve, finn, dan, cara, bob (newest follow first; the seed rows among themselves are ordered by user id, as the ticket warns). Clicking `@cara` opened `/users/<cara>`, and clicking the "5 followers" count opened the followers page.
- Bob's following page listed cara and ann; eve's following page showed "Not following anyone", and her followers page "No followers yet".
- `?limit=2` on ann's followers: page 1 had finn and dan, Load more appended cara and bob with no repeats, and the button disappeared after the last page. Going to ann's following list afterwards showed only bob (the list state was reset).
- An unknown user id on the followers page showed "User not found".
- With the backend stopped, clicking Follow showed "Could not reach the server" next to the button, and the label stayed Follow.
- `npm run build` and `npm run lint` pass; no console errors from the app.
- Seed data restored (6 follows, original counters, Redis flushed).
- Not checked: the Retry button on the list page, and the pages visually (DOM only).
