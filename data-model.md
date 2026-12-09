# Data Model

## Index
- [ERD](#erd)
- [Tables](#tables)
- [Seed data](#seed-data-dev)
- [Redis](#redis)

## ERD
```mermaid
erDiagram
    USERS {
        uuid id PK
        varchar username UK
        varchar email UK
        varchar password_hash
        varchar full_name
        varchar bio
        uuid avatar_media_id FK
        int follower_count
        int following_count
        boolean is_celebrity
        timestamptz created_at
        timestamptz updated_at
    }
    FOLLOWS {
        uuid follower_id PK, FK
        uuid followee_id PK, FK
        timestamptz created_at
    }
    MEDIA {
        uuid id PK
        uuid owner_id FK
        text s3_key
        varchar content_type
        bigint size_bytes
        enum status
        jsonb renditions
        timestamptz created_at
    }
    POSTS {
        uuid id PK
        uuid author_id FK
        uuid media_id FK, UK
        varchar caption
        enum status
        uuid idempotency_key UK
        int like_count
        timestamptz created_at
    }
    POST_LIKES {
        uuid post_id FK, UK
        uuid user_id FK, UK
        timestamptz created_at
        timestamptz deleted_at
    }
    OUTBOX_EVENTS {
        uuid id PK
        uuid aggregate_id FK
        varchar type
        jsonb payload
        boolean published
        timestamptz created_at
    }

    USERS ||--o{ FOLLOWS : "follows (follower_id)"
    USERS ||--o{ FOLLOWS : "is followed (followee_id)"
    USERS ||--o{ MEDIA : "owns"
    USERS ||--o{ POSTS : "authors"
    MEDIA ||--o| POSTS : "attached to"
    MEDIA o|--o{ USERS : "avatar of"
    POSTS ||--o{ OUTBOX_EVENTS : "emits"
    POSTS ||--o{ POST_LIKES : "liked by"
    USERS ||--o{ POST_LIKES : "likes"
```

## Tables
PostgreSQL. IDs are random UUIDs (v4).

### users
| Field | Type | Notes |
|-------|------|-------|
| id | uuid PK | |
| username | varchar(30) | unique |
| email | varchar(255) | unique |
| password_hash | varchar(100) | bcrypt/argon2 |
| full_name | varchar(100) | |
| bio | varchar(150) | |
| avatar_media_id | uuid FK → media | nullable; unused in the small version (avatars deferred) |
| follower_count | int | denormalized |
| following_count | int | denormalized |
| is_celebrity | boolean | default false; drives hybrid fan-out (unused in the small version) |
| created_at / updated_at | timestamptz | |

### follows
| Field | Type | Notes |
|-------|------|-------|
| follower_id | uuid FK → users | B |
| followee_id | uuid FK → users | A |
| created_at | timestamptz | |

PK `(follower_id, followee_id)`; index on `(followee_id, follower_id)` for follower lookups (used by fan-out).

### media
| Field | Type | Notes |
|-------|------|-------|
| id | uuid PK | |
| owner_id | uuid FK → users | |
| s3_key | text | original object |
| content_type | varchar(50) | |
| size_bytes | bigint | |
| status | enum | `UPLOADING`, `PROCESSING`, `READY`, `FAILED` |
| renditions | jsonb | `{ "640": "key", "1080": "key" }` |
| created_at | timestamptz | |

### posts
| Field | Type | Notes |
|-------|------|-------|
| id | uuid PK | |
| author_id | uuid FK → users | index `(author_id, created_at desc)` |
| media_id | uuid FK → media | unique |
| caption | varchar(2200) | |
| status | enum | `PROCESSING`, `PUBLISHED`, `DELETED` |
| idempotency_key | uuid | unique per `author_id` |
| like_count | int | default 0, `CHECK >= 0`; always equals the active rows in `post_likes` |
| created_at | timestamptz | |

### post_likes
One row per (post, user). An unlike is a logical delete: `deleted_at` is set, and a later like clears it again, so the row is revived rather than duplicated. Written in the same transaction as the `posts.like_count` change.

| Field | Type | Notes |
|-------|------|-------|
| post_id | uuid FK → posts | |
| user_id | uuid FK → users | unique together with `post_id` (`uq_post_likes`) |
| created_at | timestamptz | reset when a like is revived |
| deleted_at | timestamptz | null while the like is active |

### outbox_events
Written in the same trx as the post (transactional outbox); a relay publishes to Kafka. `aggregate_id` is the post id (logical reference, no hard FK so the outbox can outlive deleted posts).

| Field | Type | Notes |
|-------|------|-------|
| id | uuid PK | |
| aggregate_id | uuid | post id |
| type | varchar(50) | e.g. `PostPublished` |
| payload | jsonb | |
| published | boolean | default false |
| created_at | timestamptz | |

## Seed data (dev)
Liquibase changeset, `context="dev"`, in the `users` module. One shared dev password (bcrypt hash). No posts or media.

| username | follower_count | following_count |
|----------|----------------|-----------------|
| ann | 4 | 1 |
| bob | 1 | 2 |
| cara | 1 | 1 |
| dan | 0 | 1 |
| eve | 0 | 0 |
| finn | 0 | 1 |

`follows (follower → followee)`: bob→ann, cara→ann, dan→ann, finn→ann, ann→bob, bob→cara.

## Redis
Cache-aside for `post:*` and `user:*` (invalidate on write). `feed:*` is written directly by fan-out.

| Key | Type | Content |
|-----|------|---------|
| `feed:{userId}` | ZSET | member = `postId`, score = epoch ms; capped ~800 |
| `post:{postId}` | HASH | hydrated post metadata cache (TTL) |
| `user:{userId}` | HASH | profile cache (TTL) |
| `recent_posts:{authorId}` | ZSET | celebrity recent posts, read-time merge (large-scale plan only) |
