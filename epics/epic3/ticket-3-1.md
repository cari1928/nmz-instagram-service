# ticket-3-1 Upload media

**Epic:** E3 Media · **Depends on:** [ticket-1-1](../epic1/ticket-1-1.md) (auth and problem+json), ticket-0-2 (S3 config), ticket-0-3 (`media` table) · **Next:** ticket-3-2 Media ITs

## Goal
An authenticated user can upload a JPEG or PNG: request an upload, send the bytes straight to S3 with a pre-signed URL, and complete the upload. Completing generates one rendition and leaves the media `READY`.

## Scope
### Endpoints
As in [endpoints.md](../../endpoints.md#phase-1-upload-media).

| Method | Path | Success | Errors (problem+json) |
|--------|------|---------|-----------------------|
| POST | `/v1/media/uploads` | `201` `{ uploadId, uploadUrl, expiresAt }` | `400` bad content type or size |
| PUT | `{uploadUrl}` (direct to S3) | `200` | handled by S3 |
| POST | `/v1/media/uploads/{uploadId}/complete` | `200` `{ mediaId, status: "READY" }` | `400` object missing, wrong size or not a valid image; `404` unknown upload or not the owner |

`uploadId` is the id of the `media` row, and `complete` returns that same id as `mediaId`.

### Create upload
- Validate `contentType` is `image/jpeg` or `image/png`, and `sizeBytes` is between 1 and 10 485 760 (10 MB).
- Insert a `media` row: random UUID, `owner_id` = caller, `status = UPLOADING`, `s3_key = originals/{mediaId}.{jpg|png}`, `content_type`, `size_bytes`.
- Pre-signed PUT for bucket `media`, signed with the exact `Content-Type` and `Content-Length`, valid 15 minutes (`expiresAt`).

### Complete (synchronous processing, small version)
1. Load the media row; it must belong to the caller, otherwise `404` (do not reveal other users' uploads).
2. Already `READY` → return `200` with the same body (idempotent).
3. `HeadObject` on the original: it must exist and its size must equal `size_bytes`, otherwise `400`.
4. Set status `PROCESSING`, read the original and decode it with `ImageIO`.
   - Not decodable, or more than 40 megapixels → status `FAILED`, `400`.
5. Generate **one rendition**: resized to **1080 px wide**, aspect ratio kept, never upscaled (images already narrower than 1080 keep their size). Encode as JPEG (quality about 0.85). PNGs with transparency are flattened onto a white background.
6. Store it at `renditions/{mediaId}_1080.jpg` (`image/jpeg`).
7. Update the row: `renditions = {"1080": "renditions/{mediaId}_1080.jpg"}`, `status = READY`.

### Public URLs
- Config `app.s3.public-base-url` (default `http://localhost:4566/media`). A rendition URL is `public-base-url + "/" + key`. Helper in `media`, used later by posts and feed.

### Bucket CORS
- The browser (FE, `http://localhost:5173`) uploads straight to the pre-signed URL, so the bucket needs a CORS rule: allow `PUT` and `GET` from the FE origin, any headers. Add it to `instagram-service/localstack/init-s3.sh` and to the bucket bootstrap used by the ITs. Check that LocalStack applies it; if it does not, note it as a known limitation.

### Module layout
```
media/
  controller/MediaController
  service/MediaService, impl/MediaServiceImpl
  service/helpers/StorageClient (S3 put/head/get/presign), ImageRenditionService, MediaUrlBuilder
  dao/entity/Media, dao/repository/MediaRepository
  dto/CreateUploadRequest, CreateUploadResponse, CompleteUploadResponse
```
- `Media` maps `renditions` as a JSON column (`Map<String, String>`).
- Uses `AuthenticatedUser` from `common` for the caller; no dependency on `users` internals.

## Out of scope
- Reading media back (`GET` media endpoint), deleting media, cleaning up abandoned `UPLOADING` rows.
- Using media as an avatar: avatars are dropped from the small version (resolved question #20 in [epics.md](../../epics.md#open-questions)).
- Multiple renditions, moderation, async worker (large-scale plan).
- EXIF orientation: phone photos may appear rotated since `ImageIO` ignores it. Known limitation.
- Integration tests (ticket-3-2).

## Tasks
1. `Media` entity and repository (table already exists from ticket-0-3).
2. `StorageClient` over the `S3Client` / `S3Presigner` beans from ticket-0-2.
3. `ImageRenditionService` (decode, size guard, resize, flatten, JPEG encode).
4. `MediaServiceImpl.createUpload` and `complete`, `MediaController`, DTOs and validation.
5. `MediaUrlBuilder` and the `app.s3.public-base-url` setting.
6. Bucket CORS in the LocalStack init script.
7. Unit tests (below).

## Unit tests (module only, no Spring context, no infra)
- Create upload: rejects other content types, zero and over-10-MB sizes; saves a row with `UPLOADING`, the right key and owner; asks the presigner for a 15-minute URL.
- Complete: other user's upload → not found; already `READY` → returns without touching S3; object missing or size mismatch → bad request; undecodable bytes → `FAILED` + bad request; success → rendition stored and row `READY` with the `renditions` map.
- `ImageRenditionService` (images generated in memory with `BufferedImage`): 2000 px wide → 1080 wide with the aspect ratio kept; 800 px wide → unchanged size; PNG with transparency → opaque JPEG with white background; over 40 megapixels → rejected; output decodes as JPEG.
- `MediaUrlBuilder`: builds `base/key` without double slashes.
- `StorageClient` is mocked.

## Acceptance criteria
Checked by hand with curl (docker compose + `app`), logged in as `ann`:
- `POST /v1/media/uploads` returns `201`; the row exists with `UPLOADING`.
- `PUT` of a real JPEG to `uploadUrl` succeeds; `POST .../complete` returns `READY`.
- The rendition exists in the bucket under `renditions/`, is 1080 px wide, and is a valid JPEG; the row has the `renditions` map.
- `contentType` `image/gif` and `sizeBytes` over 10 MB return `400` problem+json.
- Uploading non-image bytes and completing returns `400` and the row is `FAILED`.
- Completing as `bob` an upload created by `ann` returns `404`.
- Completing twice returns `200` with the same body and does not regenerate the rendition.
- Unit tests pass with `mvn test`.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- Unit tests in the module; the integration tests come in ticket-3-2.

## Things to be aware of
- **Processing is synchronous:** `POST .../complete` decodes and resizes the image inside the request, so large images make that call slow. The async media worker is the large-scale plan.
- **EXIF orientation is ignored:** `ImageIO` does not apply it, so some phone photos can come out rotated.
- **Only one rendition exists (`1080`):** anything that expects the `640` entry shown in some `endpoints.md` examples will not find it in the small version.
- **Abandoned uploads stay in the database:** rows left in `UPLOADING` and objects under `originals/` are never cleaned up.
- **`uploadId` and `mediaId` are the same UUID,** because the row is created on the first call.
- **Bucket policy is not enforced locally** (LocalStack Community), so `originals/` is readable by anyone who knows the URL.
- **Browser uploads depend on the bucket CORS rule** added to `localstack/init-s3.sh`; it is checked by hand when the FE upload page exists (ticket-9-1).
