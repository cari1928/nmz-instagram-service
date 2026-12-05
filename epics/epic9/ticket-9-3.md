# ticket-9-3 Posts on profile page

**Epic:** E9 FE Posts and Feed · **Depends on:** [ticket-8-2](../epic8/ticket-8-2.md) (profile page), [ticket-4-3](../epic4/ticket-4-3.md) (`GET /v1/users/{id}/posts`) · **Next:** none (last FE ticket)

## Goal
A user's profile page shows their posts, newest first, so the result of posting can be checked without going through the feed.

## Scope
### Posts section on `/users/:userId`
- In the area reserved by ticket-8-2, load `GET /v1/users/{userId}/posts?limit=20` and show the posts as a grid of images with the caption underneath each.
- The image is the `1080` entry of `media` (fall back to any entry present), `loading="lazy"`, scaled with CSS; clicking it opens the full image URL in a new tab (there is no post detail page).
- Captions are plain text only.
- **Load more** button using `nextCursor`, hidden when it is `null`; duplicates by `postId` are ignored.
- States: loading, empty ("No posts yet"), and errors with retry. Errors in this section do not hide the profile header.
- The section reloads when `:userId` changes, and starts over (clearing items and cursor) instead of mixing two users' posts.
- Reuses the `PostImage` piece from ticket-9-2 if that ticket is done; otherwise create it here and let ticket-9-2 reuse it.

## Out of scope
- A post detail page, deleting or editing posts, likes and comments.
- Showing unpublished posts, even to their author (the endpoint returns `PUBLISHED` posts only).

## Tasks
1. `ProfilePosts` component with load, Load more and the states.
2. Image grid CSS, and the shared `PostImage` if it does not exist yet.
3. Wire it into `ProfilePage`.

## Acceptance criteria
Checked by hand against the running stack and `app`:
- After `ann` publishes a post with ticket-9-1, her profile shows it at the top of the grid right away (this endpoint reads the database directly, so there is no delay), with its caption.
- Another user (`bob`) opening ann's profile sees the same posts.
- `eve`'s profile (no posts) shows "No posts yet".
- With more than 20 posts, **Load more** appends the next page without repeats and disappears after the last page.
- Moving from ann's profile to bob's through the nav and the back button never shows ann's posts under bob.
- A caption with HTML is shown literally.
- With the backend stopped the posts section shows its error state and the profile header stays visible.
- `npm run build` and `npm run lint` pass; the console shows no errors.

## Definition of done
- Meets the acceptance criteria and was checked by hand; test posts are removed afterwards.
- No automated FE tests.

## Things to be aware of
- **Not the same data as the feed:** this list is the user's own published posts straight from the database; the feed is assembled from Redis by fan-out. A post can appear here before it shows up in followers' feeds.
- **Only `PUBLISHED` posts are listed:** a post that is `PROCESSING` or `DELETED` never appears, not even for its author. In the small version posts are `PUBLISHED` from creation.
- **Reset the list when the route changes:** the profile component is reused between users, so items, cursor and in-flight requests must be cleared (and aborted) when `:userId` changes.
- **The images load from the local S3 endpoint,** not a CDN; broken images usually mean LocalStack was reset while the database still has the rows.
- **No delete endpoint exists,** so test posts have to be removed with SQL or by resetting the dev data.

## Implementation notes (in progress)
- **`ProfilePosts`** (`src/components`): reuses `usePostPages` and `PostImage` from ticket-9-2 with the path `/v1/users/{userId}/posts`. It is keyed by user id, so moving to another profile drops the old items and cursor and aborts the old request (the whole profile content is keyed too, from ticket-8-2). It renders a 3-column grid; each image is a link (`target="_blank"`, `rel="noreferrer"`) to the image URL, with the caption underneath as plain text. States: "Loading posts...", "No posts yet", error with Retry, an inline error when Load more fails, and **Load more** (hidden when `nextCursor` is `null`). The section sits under the profile header and handles its own errors, so a failing posts call never hides the header.
- Wired into `ProfilePage` in the area reserved by ticket-8-2.

### Verified by hand (Vite dev server, headless Chrome; Postgres from the `instagram-service` compose project on port 5433, Redis, Kafka and S3 from the `instagram-service-2` stack; backend as described in the ticket-9-2 notes)
- With 26 posts by `ann` (the oldest has the caption `Sunset <b>html</b>`): her profile as ann showed the first 20, newest first (`newest`, `bulk 24`, `bulk 23`, ...), **Load more** appended the rest (26 in total, no duplicates) and then disappeared. The image link opens the 1080 rendition URL in a new tab. The HTML caption is literal (no child elements in any caption).
- As `bob`, ann's profile shows the same posts. `eve`'s profile shows "No posts yet".
- Going from ann's profile to bob's by a history change showed "Loading..." and then "No posts yet", never one of ann's posts; going back showed ann's 20 again.
- With the posts requests failing (two failures, since StrictMode sends the request twice in development) the header stayed (`@ann`, name, counts, Unfollow button) and the section showed "Could not reach the server" with Retry, which loaded the grid once the requests passed.
- `npm run build` and `npm run lint` pass; no console errors from the app.
- Cleanup: test posts, media and outbox rows were deleted from my Postgres, the objects were removed from the shared S3 bucket (it was empty before) and Redis was flushed (it was empty before). Not removed: the `post-published` Kafka messages and the `fanout` consumer group offsets in the service-2 Kafka.
- Not checked: images that fail to load (broken URL), a real stopped backend for this section (the posts requests were failed in the browser so the header could still load), and the layout visually.
