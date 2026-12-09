# Endpoints

## Index
- [Phase 1: Upload media](#phase-1-upload-media)
  - [POST `/v1/media/uploads`](#post-v1mediauploads)
  - [PUT `{uploadUrl}`](#put-uploadurl-direct-to-s3)
  - [POST `/v1/media/uploads/{uploadId}/complete`](#post-v1mediauploadsuploadidcomplete)
- [Phase 2: Create post](#phase-2-create-post)
  - [POST `/v1/posts`](#post-v1posts)
  - [GET `/v1/posts/{postId}`](#get-v1postspostid)
  - [PATCH `/v1/posts/{postId}`](#patch-v1postspostid)
- [Phase 3: Fan-out (internal)](#phase-3-fan-out-internal)
  - [GET `/internal/v1/users/{userId}/followers`](#get-internalv1usersuseridfollowerscursorlimit1000)
  - [Kafka event `PostPublished`](#kafka-event-postpublished)
- [Phase 4: Read feed](#phase-4-read-feed)
  - [GET `/v1/feed`](#get-v1feedcursorlimit20)
- [Users](#users)
  - [POST `/v1/auth/register`](#post-v1authregister)
  - [POST `/v1/auth/login`](#post-v1authlogin)
  - [GET `/v1/users/me`](#get-v1usersme)
  - [PATCH `/v1/users/me`](#patch-v1usersme)
  - [GET `/v1/users/{userId}`](#get-v1usersuserid)
  - [GET `/v1/users/{userId}/followers`](#get-v1usersuseridfollowerscursorlimit20)
  - [GET `/v1/users/{userId}/following`](#get-v1usersuseridfollowingcursorlimit20)
  - [GET `/v1/users/{userId}/posts`](#get-v1usersuseridpostscursorlimit20)
- [Follows](#follows)
  - [POST `/v1/users/{userId}/follow`](#post-v1usersuseridfollow)
  - [DELETE `/v1/users/{userId}/follow`](#delete-v1usersuseridfollow)

All public endpoints require `Authorization: Bearer <jwt>` (access token, 1 h, no refresh), except register and login.

Media URLs in responses (`https://cdn.../...` in the examples below) point to the local LocalStack S3 bucket in the small version, e.g. `http://localhost:4566/media/...`. A CDN replaces them in the large-scale plan.

Avatars are not part of the small version: `avatarUrl` is always `null` in responses (the field stays so the contract does not change) and `PATCH /v1/users/me` has no avatar field.

Pagination: `limit` defaults to 20, max 50 (larger values are capped).

Cursors for the feed and for a user's posts are opaque: Base64 of `epochMs:postId`. Clients must not parse them.

Errors use RFC 7807 (`Content-Type: application/problem+json`):
```json
{ "type": "about:blank", "title": "Not Found", "status": 404, "detail": "User u_X does not exist", "instance": "/v1/users/u_X" }
```

## Phase 1: Upload media

### POST `/v1/media/uploads`
Request
```json
{ "contentType": "image/jpeg", "sizeBytes": 2483921 }
```
Response `201`
```json
{ "uploadId": "u_123", "uploadUrl": "https://s3.../pre-signed", "expiresAt": "2026-12-05T10:15:00Z" }
```

Constraints: `contentType` must be `image/jpeg` or `image/png`; `sizeBytes` max 10 MB (10485760). Otherwise `400` problem+json. `uploadId` is the id of the media row; `complete` returns the same value as `mediaId`. The small version generates a single `1080` rendition.

### PUT `{uploadUrl}` (direct to S3)
Request: raw image bytes
Response `200`: empty

### POST `/v1/media/uploads/{uploadId}/complete`
Request
```json
{}
```
Response `200`
```json
{ "mediaId": "m_456", "status": "READY" }
```
Small version: rendition is generated inline, so status is `READY`. Large-scale plan: returns `PROCESSING` and an async worker sets `READY` later.

## Phase 2: Create post

### POST `/v1/posts`
Header: `Idempotency-Key: <uuid>`

Request
```json
{ "mediaId": "m_456", "caption": "Sunset!" }
```
Response `201`
```json
{ "postId": "p_789", "status": "PUBLISHED", "createdAt": "2026-12-05T10:00:00Z" }
```
Small version: the media is already `READY`, so the post is `PUBLISHED` immediately (`201`). Replaying the same `Idempotency-Key` returns the original post with `200`. In the large-scale plan the status is `PROCESSING` until the async media worker finishes.

### GET `/v1/posts/{postId}`
Response `200`
```json
{
  "postId": "p_789",
  "author": { "id": "u_A", "username": "a", "avatarUrl": null },
  "media": { "640": "https://cdn.../m_456_640.webp", "1080": "https://cdn.../m_456_1080.webp" },
  "caption": "Sunset!",
  "status": "PUBLISHED",
  "createdAt": "2026-12-05T10:00:00Z"
}
```

### PATCH `/v1/posts/{postId}`
Changes the caption of your own post. **Caption is the only editable field today** and it is mandatory in the body; more fields may be added later without changing the endpoint.

Request
```json
{ "caption": "New text" }
```
Response `204`, no body. The client only has to refresh its view to see the change (`GET /v1/posts/{postId}`, the feed and the user's posts all show the new caption).

Rules: `caption` may be an empty string (the post then has no text), max 2200 characters.

| Status | When |
|--------|------|
| `400` | `caption` null, missing or not a string (`"caption cannot be null"`), longer than 2200 characters (`"caption must be at most 2200 characters"`), no body or malformed JSON, malformed `postId` |
| `401` | no or invalid token |
| `403` | the post is `PUBLISHED` and the caller is not its author |
| `404` | the post does not exist or is `DELETED`; or it is not `PUBLISHED` and the caller is not its author (same as `GET`, hidden posts are not revealed) |

Concurrent edits are applied one after the other; the last one wins.

## Phase 3: Fan-out (internal)
Triggered by Kafka event `PostPublished`, not by a client. Only internal calls:

### GET `/internal/v1/users/{userId}/followers?cursor=&limit=1000`
Response `200`
```json
{ "followerIds": ["u_B", "u_C"], "nextCursor": "abc" }
```

### Kafka event `PostPublished`
```json
{ "postId": "p_789", "authorId": "u_A", "createdAt": "2026-12-05T10:00:05Z" }
```

## Phase 4: Read feed

### GET `/v1/feed?cursor=&limit=20`
Response `200`
```json
{
  "items": [
    {
      "postId": "p_789",
      "author": { "id": "u_A", "username": "a", "avatarUrl": null },
      "media": { "640": "https://cdn.../m_456_640.webp" },
      "caption": "Sunset!",
      "createdAt": "2026-12-05T10:00:00Z"
    }
  ],
  "nextCursor": "xyz"
}
```

## Users

### POST `/v1/auth/register`
Request
```json
{ "username": "a", "email": "a@example.com", "password": "secret123" }
```
Response `201`
```json
{ "userId": "u_A", "username": "a" }
```

Password rule: minimum 8 characters, no other rules (stored as bcrypt). Invalid input returns `400` problem+json.

### POST `/v1/auth/login`
Request
```json
{ "email": "a@example.com", "password": "secret123" }
```
Response `200`
```json
{ "accessToken": "jwt...", "expiresIn": 3600 }
```

### GET `/v1/users/me`
Response `200`
```json
{ "id": "u_A", "username": "a", "email": "a@example.com", "fullName": "Ann", "bio": "", "avatarUrl": null, "followerCount": 10, "followingCount": 4 }
```

### PATCH `/v1/users/me`
Request
```json
{ "fullName": "Ann Lee", "bio": "hello" }
```
Response `200`: same as `GET /v1/users/me`

### GET `/v1/users/{userId}`
Response `200`
```json
{ "id": "u_A", "username": "a", "fullName": "Ann Lee", "bio": "hello", "avatarUrl": null, "followerCount": 10, "followingCount": 4, "isFollowedByMe": true }
```

### GET `/v1/users/{userId}/followers?cursor=&limit=20`
### GET `/v1/users/{userId}/following?cursor=&limit=20`
Response `200`
```json
{ "users": [{ "id": "u_B", "username": "b", "avatarUrl": null }], "nextCursor": "abc" }
```

### GET `/v1/users/{userId}/posts?cursor=&limit=20`
Not part of the main requirements; a helper for profile pages and for testing. Returns the user's `PUBLISHED` posts, newest first (`DELETED` and unpublished posts are excluded). Any authenticated user can read any user's posts. `404` if the user does not exist.

Response `200`
```json
{
  "items": [
    {
      "postId": "p_789",
      "author": { "id": "u_A", "username": "a", "avatarUrl": null },
      "media": { "640": "https://cdn.../m_456_640.webp" },
      "caption": "Sunset!",
      "createdAt": "2026-12-05T10:00:00Z"
    }
  ],
  "nextCursor": "xyz"
}
```

## Follows

### POST `/v1/users/{userId}/follow`
Request: `{}`
Response `200`
```json
{ "following": true }
```

### DELETE `/v1/users/{userId}/follow`
Response `200`
```json
{ "following": false }
```
