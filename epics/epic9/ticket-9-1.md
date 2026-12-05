# ticket-9-1 New post page

**Epic:** E9 FE Posts and Feed · **Depends on:** [ticket-8-1](../epic8/ticket-8-1.md) (login), [ticket-3-1](../epic3/ticket-3-1.md) (media upload), [ticket-4-1](../epic4/ticket-4-1.md) (create post) · **Next:** ticket-9-2 Feed page

## Goal
A logged-in user can pick a JPEG or PNG, add a caption and publish it. The page runs the whole upload flow: request an upload, send the file straight to S3, complete it, create the post.

## Scope
### Page (`/new`)
- A file picker (`accept="image/jpeg,image/png"`), an image preview of the chosen file, a caption textarea (max 2200 characters, with a counter) and a **Post** button.
- Client-side checks before anything is sent: type must be `image/jpeg` or `image/png`, size at most 10 MB (10 485 760 bytes), and a file must be chosen. The backend checks again.

### The flow (one submit, four calls)
1. `POST /v1/media/uploads` with `{ contentType, sizeBytes }` from the file → `uploadId`, `uploadUrl`.
2. `PUT <uploadUrl>` with the file as the body and header `Content-Type` equal to the file's type. This request goes **directly to S3, not through the API client**: no `Authorization` header and no proxy (the URL is already signed and points at the S3 endpoint). The browser sets `Content-Length` itself; it must equal the declared size.
3. `POST /v1/media/uploads/{uploadId}/complete` → `{ mediaId, status: READY }`. The backend resizes the image during this call, so it can take a moment.
4. `POST /v1/posts` with `{ mediaId, caption }` and an `Idempotency-Key` header holding a UUID from `crypto.randomUUID()`.

- The page shows which step is running ("Uploading…", "Processing image…", "Publishing…") and the form is disabled meanwhile.
- **Retries:** the UUID is generated once per submit attempt and kept in state. If the page fails at a step, the **Retry** button continues from that step instead of starting over (reusing `uploadId` and `mediaId`); a retried step 4 reuses the same `Idempotency-Key`, so it cannot create two posts. After a failed step 2 the signed URL may have expired (15 minutes); then the flow restarts from step 1.
- **Success:** go to the feed (`/`) with a short "Posted" notice. Choosing a new file or leaving the page resets the stored ids and key.
- **Errors:** `400` and `409` problem details are shown with their `detail`; a failure of the `PUT` (no HTTP error body is readable) shows "Upload to storage failed", plus a hint to check the bucket CORS rule if the browser console shows a CORS error.

## Out of scope
- Cropping, filters, multiple images, drag and drop, upload progress percentage.
- Editing or deleting a post.
- Showing the new post right away: that is the feed's job (ticket-9-2), and it arrives asynchronously.

## Tasks
1. `NewPostPage` with file picker, preview, caption and client-side checks.
2. The upload steps as small functions in `src/api/` (create upload, direct `PUT`, complete, create post).
3. Step state machine with retry from the failed step and the per-attempt idempotency key.
4. Basic CSS and error display.

## Acceptance criteria
Checked by hand against the running stack and `app`, logged in as `ann`:
- Choosing a valid JPEG (for example 2000×1500), typing a caption and pressing **Post** runs the four steps, then lands on the feed; the post exists via `GET /v1/users/{annId}/posts`, and its image URL downloads a 1080 px-wide JPEG.
- A PNG with transparency also works.
- A GIF, a file over 10 MB and no file are rejected before any request is sent; a 2201-character caption is blocked.
- With the backend stopped after step 1, the page shows the failing step and **Retry** works once the backend is back, without creating a second media row or post (check the tables).
- A forced failure of step 4 followed by Retry creates exactly one post (same `Idempotency-Key`).
- A caption with `<b>html</b>` is stored as text (see the feed in ticket-9-2).
- Opening the browser network tab shows the `PUT` going to the S3 endpoint without an `Authorization` header and succeeding (the bucket CORS rule from ticket-3-1 is in effect).
- `npm run build` and `npm run lint` pass; the console shows no errors.

## Definition of done
- Meets the acceptance criteria and was checked by hand; test posts, media and bucket objects are removed afterwards.
- No automated FE tests.

## Things to be aware of
- **This is the only real cross-origin call:** the `PUT` goes from `http://localhost:5173` to the S3 endpoint (`http://localhost:4566`), so it depends on the bucket CORS rule added in ticket-3-1. LocalStack Community may not apply it; check this early, because there is no easy workaround: the signed URL includes the host, so a proxy that changes the host breaks the signature.
- **Do not add the API token to the `PUT`:** the signature covers the headers, and an extra `Authorization` header breaks the upload or triggers a CORS preflight failure.
- **`Content-Type` and size must match what was declared in step 1,** because both are part of the pre-signed URL.
- **`complete` is synchronous and can be slow** for large images; keep the "Processing image…" state visible and do not time out early.
- **The new post may not appear in the feed instantly:** it goes through the outbox relay, Kafka and the fan-out consumer first, usually within a second or two.
- **Captions are plain text:** render them as text in the UI, never as HTML.
- **Abandoned uploads stay behind:** leaving the page after step 1 or 3 leaves a media row and objects that nothing cleans up in the small version.

## Implementation notes (in progress)
- **API functions** in `src/api/uploads.ts`: `createUpload`, `putToStorage` (plain `fetch` with only `Content-Type`; no token, no proxy), `completeUpload`, `createPost` (with the `Idempotency-Key` header through `apiFetch`), plus the limits (types, 10 MB, 2200 characters). A failed or CORS-blocked `PUT` becomes an `ApiError` titled "Upload to storage failed" with the CORS hint.
- **`NewPostPage`:** file picker (`accept` JPEG and PNG), preview from an object URL (revoked on change), caption textarea with a counter, client checks (file chosen, type, size, caption length) before any request.
- **Steps and retry:** the state of the current attempt (idempotency key from `crypto.randomUUID()`, `uploadId`, signed URL and expiry, whether the file was stored, `mediaId`) is kept in a ref. `run()` executes only the steps not done yet and shows "Requesting upload...", "Uploading...", "Processing image...", "Publishing...". On a failure the message names the step and a **Retry** button continues from there; **Start over** drops the attempt (new key on the next submit). A failure before the file was stored, after the signed URL expired, clears the `uploadId` so the retry restarts at step 1. While an attempt exists the file and caption stay locked, so a retry always sends the same post (a changed caption with the same key would be a different request under one key).
- **Success** navigates to `/` with `{ posted: true }` in the router state (the feed shows the notice, ticket-9-2).
- Test files used: a 2000x1500 JPEG, an 800x600 PNG with transparency, a GIF and a JPEG-named file of 11 MB.

### Verified by hand (compose stack, Vite dev server, headless Chrome, logged in as `ann`; see "Backend used" in the ticket-9-2 notes)
- A 2000x1500 JPEG with caption `Sunset <b>html</b>`: the page showed "Uploading...", the inputs were disabled, then it landed on `/`. The requests were `POST /v1/media/uploads`, `PUT` to `http://localhost:4566/media/originals/<id>.jpg` (plus the browser's `OPTIONS` preflight), `POST .../complete` and `POST /v1/posts` with an `Idempotency-Key`. **The `PUT` carried no `Authorization` header and succeeded**, so the bucket CORS rule works with LocalStack.
- The post is listed by `GET /v1/users/<ann>/posts`; its image URL downloads a `1080 x 810` JPEG. A PNG with transparency also posted; its rendition is a JPEG of `800 x 600` (the backend does not enlarge images smaller than 1080 px wide).
- No file, a GIF and an 11 MB file each showed a message and sent no request; a 2201-character caption showed `2201/2200` in red and disabled Post (0 requests in total).
- Failure at step 3 (the `/complete` request was made to fail in the browser): the page showed "Processing image failed: Could not reach the server" with Retry and Start over; one media row existed and no post. **Retry** called only `/complete` and `/v1/posts` (no new upload), ending with exactly one media row and one post.
- Step 4 with the response lost (the server created the post, the page saw a failure): Retry sent the same `Idempotency-Key` and the table still had exactly one new post.
- The caption `<b>html</b>` is stored as text and shown literally in the feed.
- `npm run build` and `npm run lint` pass; no console errors from the app.
- Not checked: step 2 failing (a real S3 outage or expiry), and the expired-URL restart from step 1 (it would need a 15-minute wait); the layout visually. The test posts and media are removed at the end of the E9 run (see the ticket-9-3 notes).
