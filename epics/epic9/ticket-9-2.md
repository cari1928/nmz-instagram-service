# ticket-9-2 Feed page

**Epic:** E9 FE Posts and Feed · **Depends on:** [ticket-8-1](../epic8/ticket-8-1.md) (login), [ticket-6-1](../epic6/ticket-6-1.md) (`GET /v1/feed`) · **Next:** ticket-9-3 Posts on profile page

## Goal
The home page (`/`) shows the logged-in user's feed: posts from the people they follow and their own, newest first, with more loaded on demand.

## Scope
### Page (`/`)
- Loads `GET /v1/feed?limit=20` and shows each item as a post card:
  - **author**: avatar placeholder and `@username`, linking to `/users/{authorId}`;
  - **image**: the `1080` entry of `media` (if that key is missing, use any entry present); `loading="lazy"`; `alt` text from the caption or "Photo by @username";
  - **caption** as plain text (never HTML);
  - **time**: `createdAt` shown as a short relative time ("2 min ago"), with the full date in the `title` attribute.
- **Load more** button using `nextCursor`, hidden when `nextCursor` is `null`; new items are appended and duplicates (same `postId`) are ignored.
- **Refresh** button that reloads the first page (a new post appears at the top; the feed does not poll or update by itself).
- States: loading, empty ("Your feed is empty. Follow someone or post something."), error with a retry, and an inline error if "Load more" fails (keeping what is already shown).
- A reusable `PostImage` / `PostCard` piece that picks the media URL and renders the caption safely; ticket-9-3 reuses the image part.
- If the notice "Posted" arrives from ticket-9-1 (router state), show it once above the list.

## Out of scope
- Likes, comments, sharing, a post detail page, infinite scroll, real-time updates.
- Following or unfollowing from the feed.

## Tasks
1. `FeedPage` with first load, Load more, Refresh and the states.
2. `PostCard` and `PostImage` components, and a small relative-time helper.
3. Types for the feed item in `src/api/types.ts` (if not there yet) and basic CSS.

## Acceptance criteria
Checked by hand against the running stack and `app`:
- After `ann` posts (ticket-9-1), logging in as `bob` shows the post at the top of the feed with `@ann`, the caption and the image; clicking `@ann` opens her profile. Ann herself also sees it (decision #10).
- Logged in as `eve` (follows nobody), the empty message shows.
- Posts appear newest first. Creating another post as `ann` and pressing **Refresh** as `bob` shows it at the top.
- With more than 20 posts (made with the bulk SQL used in the ITs, or by posting repeatedly), **Load more** appends the next page without repeats and disappears after the last page.
- After `bob` unfollows `ann`, **Refresh** no longer shows ann's posts (the read-time filter of ticket-6-1).
- A caption containing `<script>` or `<b>` is shown literally, not interpreted.
- With the backend stopped, the page shows the error state with a retry that works once the backend is back.
- `npm run build` and `npm run lint` pass; the console shows no errors.

## Definition of done
- Meets the acceptance criteria and was checked by hand; test posts are removed afterwards.
- No automated FE tests.

## Things to be aware of
- **The feed can lag behind a post by a second or two:** it goes through the outbox relay, Kafka and the fan-out consumer, so a post made a moment ago may need a **Refresh**.
- **The feed is capped at about 800 entries per user:** old posts silently disappear from the end of very long feeds.
- **Posts from unfollowed authors are filtered by the server on read,** so a page can come back with fewer than 20 items even though `nextCursor` is not `null`; the page must keep working with short pages.
- **There is no `likeCount` field** (removed from the contract until likes exist) and `avatarUrl` is always `null`.
- **Render captions as text only:** React escapes strings by default; do not use `dangerouslySetInnerHTML`.
- **Image URLs point at the local S3 endpoint** (`http://localhost:4566/media/...`) in the small version, not at a CDN.
- **Depends on ticket-6-1,** which was not written yet when this ticket was created; check the final response shape against [endpoints.md](../../endpoints.md#phase-4-read-feed).

## Implementation notes (in progress)
- **Shared pieces** (reused by ticket-9-3): `usePostPages(path)` in `src/api/` (first page with `limit=20`, `loadMore` with the cursor and de-duplication by `postId`, `reload` that keeps the old list on screen, separate errors for the first load and for Load more), `PostImage` (the 1080 rendition or any present, `loading="lazy"`), `utils/media.ts` (`imageUrl`), `utils/relativeTime.ts`.
- **`PostCard`:** author avatar and `@username` linking to the profile, image with alt text from the caption (or "Photo by @username"), caption as a plain React text node, relative time with the full date in `title`.
- **`FeedPage`:** loading, empty text, error with Retry, inline error when Load more fails (the items stay), Refresh, and the one-time "Posted" notice read from the router state and then cleared from the history entry (so a reload does not show it again).
- **Backend used for the checks:** the `fanout` and `feed` modules of `instagram-service/` are still empty (package files only), so `GET /v1/feed` does not exist there; that code is in `instagram-service-2/` (it has no CORS change, which the Vite proxy does not need). To test, a copy of `instagram-service-2/` was built in a scratch folder (nothing in either folder was changed or built) and run against the same compose stack. The FE itself does not depend on which copy is used. **The two folders have diverged and need merging.**

### Verified by hand (compose stack, that backend jar, Vite dev server, headless Chrome)
- As `bob` (follows ann): the feed listed ann's posts newest first, the top card showed `@ann`, the caption, the 1080 image (natural width 1080, `loading="lazy"`, alt from the caption) and "1 min ago" with the full date in the `title`; clicking the author link opened `/users/<ann>`. `ann` sees her own posts too. `eve` (follows nobody) sees "Your feed is empty. Follow someone or post something."
- A caption `Sunset <b>html</b>` is shown literally (the caption element has no child elements).
- A new post by ann appeared at the top after pressing Refresh as bob (it had already been fanned out after 2.5 s).
- With 27 posts: the first page showed 20 cards with Load more; Load more made it 27 with no duplicates and the button disappeared. After `bob` unfollowed ann, Refresh showed the empty message; after he followed again, Refresh showed 20 cards again.
- Posting from the UI landed on `/` with the "Posted..." notice; after a reload the notice was gone.
- With the backend stopped: Load more showed "Could not reach the server" and the 20 cards stayed; reloading the page showed the error with a Retry button, which loaded the feed once the backend was back.
- `npm run build` and `npm run lint` pass; no console errors from the app.
- Not checked: a short page with a non-null cursor (no way to produce one by hand), the feed cap of about 800 entries, and the layout visually.
