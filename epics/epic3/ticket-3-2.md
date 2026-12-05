# ticket-3-2 Media ITs

**Epic:** E3 Media · **Depends on:** [ticket-3-1](ticket-3-1.md), [ticket-0-4](../epic0/ticket-0-4.md) (IT base), [ticket-1-1](../epic1/ticket-1-1.md) (auth; the `AuthHelper` comes from ticket-1-3, or log in directly with the login endpoint if ticket-1-3 is not done yet) · **Next:** E4 Posts

## Goal
Integration tests in the `it` module that run the full upload flow against the real app, Postgres and the LocalStack S3 store: request an upload, PUT the bytes to the pre-signed URL, complete, and verify the rendition. This is the last ticket of E3.

## Scope
All tests extend `AbstractIT` (ticket-0-4), use the `dev` seed, and call `TestDataReset` after each test. `TestDataReset` must also remove the objects the tests put in the bucket (see Helpers).

### Helpers added here
- `ImageFixtures`: builds test images in memory (`BufferedImage` → JPEG/PNG bytes): a 2000×1500 JPEG, a 600×400 JPEG, a 1500×1000 PNG with a transparent area, a 5000 px × 9000 px image (over 40 megapixels), and a few bytes of non-image data. No binary files are committed.
- `MediaFlow`: runs the three calls (create, PUT to `uploadUrl` with a plain HTTP client, complete) and returns the ids and responses; individual steps can also be called on their own.
- `TestDataReset` (extended): also deletes every object under `originals/` and `renditions/` in the `media` bucket and the rows in `media`.

### `MediaUploadIT` (happy path)
- JPEG 2000×1500: `POST /v1/media/uploads` returns `201` with `uploadId`, `uploadUrl`, `expiresAt` about 15 minutes ahead; the row exists with `UPLOADING`, owner = ann, key `originals/{id}.jpg`.
- PUT the bytes to `uploadUrl` returns `200`; the original object exists in the bucket.
- `POST .../complete` returns `200` `{ mediaId, status: READY }` with `mediaId` equal to `uploadId`.
- The rendition exists at `renditions/{id}_1080.jpg`, is a valid JPEG, **1080 px wide** with the 4:3 aspect ratio kept (1080×810), and the row has `renditions = {"1080": "renditions/{id}_1080.jpg"}` and status `READY`.
- The URL built from `app.s3.public-base-url` and the key downloads the same rendition (HTTP GET without credentials; this works on LocalStack even though it does not enforce policies).
- PNG with transparency: rendition is an opaque JPEG; the previously transparent area is white.
- 600×400 JPEG: rendition keeps 600×400 (no upscaling).

### `MediaValidationIT` (create and complete errors)
- `contentType` `image/gif` → `400` problem+json; no row created.
- `sizeBytes` 0 and 10 485 761 → `400`; exactly 10 485 760 → `201`.
- Missing body fields → `400` with the `errors` list.
- Complete without having PUT any object → `400`; the row stays `UPLOADING`.
- PUT a different number of bytes than declared → S3 rejects the PUT (signed `Content-Length`); if LocalStack does not enforce this, complete returns `400` on the size check instead. The test asserts whichever applies and notes it.
- PUT non-image bytes, then complete → `400` and status `FAILED`; no rendition in the bucket.
- Image over 40 megapixels → `400` and status `FAILED`.
- Complete for an unknown `uploadId` → `404`; malformed id → `400`.

### `MediaSecurityIT` (ownership and auth)
- No token on any of the three endpoints (create, complete) → `401` problem+json.
- Bob completing ann's upload → `404`; the row stays `UPLOADING` and no rendition is created.
- Calling complete twice → both `200` with the same body; the rendition object is not rewritten (same `lastModified` or ETag on the second call).
- Two users upload at the same time (different ids, keys under their own ids) without interfering.

### Expired URL
- Not covered by an IT (the URL is valid for 15 minutes and the clock is not controllable); the unit test of ticket-3-1 checks that the presigner is asked for 15 minutes.

## Out of scope
- Posts using media (E4) and any feed behavior.
- Bucket policy enforcement (LocalStack Community does not enforce it, see resolved question #19).
- Browser CORS behavior: it is checked by hand when the FE upload page exists (ticket-9-1).
- Load or performance testing.

## Tasks
1. `ImageFixtures` and `MediaFlow` helpers.
2. Extend `TestDataReset` to empty the `media` table and the bucket's `originals/` and `renditions/` prefixes.
3. `MediaUploadIT`, `MediaValidationIT`, `MediaSecurityIT`.
4. Image assertions: read the rendition back with `ImageIO` and check width, height and the sampled pixel of the formerly transparent area.
5. Verify the tests are order-independent (run twice and in shuffled order).

## Acceptance criteria
- `mvn verify` from `instagram-service/` passes with Docker running; all new ITs are green.
- Running the IT suite twice in a row gives the same result; afterwards the `media` table is empty and the bucket has no objects.
- Tests pass in any order and none relies on data created by another test.
- Image assertions use decoded pixels and dimensions, not only status codes.
- `mvn test` still starts no containers.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- When this ticket is `DONE`, E3 is `DONE`: update the status in [epic-3.md](epic-3.md) and in the epic map in [epics.md](../../epics.md#epic-map).

## Things to be aware of
- **PUT with the wrong size:** the pre-signed URL signs `Content-Length`, but LocalStack may not enforce it. The test asserts whichever applies: S3 rejects the PUT, or complete returns `400` on the size check. Note in the test which one happened.
- **Image assertions:** they check decoded dimensions and pixels (width, height, the formerly transparent area), not only status codes.
- **Expired pre-signed URL is not covered:** the 15-minute window cannot be tested without a controllable clock. The unit test in ticket-3-1 only checks that the presigner is asked for 15 minutes.
- **Browser CORS is not covered:** it is checked by hand once the FE upload page exists (ticket-9-1).
- **Bucket policy is not enforced:** LocalStack Community ignores it (resolved question #19), so no test can prove `originals/` is private.
- **`AuthHelper` dependency:** it comes from ticket-1-3. If E3 gets ahead of E1, log in directly through the login endpoint instead.
