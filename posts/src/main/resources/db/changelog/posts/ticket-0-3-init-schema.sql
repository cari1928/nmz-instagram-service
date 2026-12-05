--liquibase formatted sql

--changeset dev:posts-001-create-posts
CREATE TABLE posts (
    id              uuid         PRIMARY KEY,
    author_id       uuid         NOT NULL REFERENCES users (id),
    media_id        uuid         NOT NULL REFERENCES media (id),
    caption         varchar(2200),
    status          varchar(20)  NOT NULL,
    idempotency_key uuid         NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uq_posts_media UNIQUE (media_id),
    CONSTRAINT uq_posts_author_idempotency UNIQUE (author_id, idempotency_key),
    CONSTRAINT ck_posts_status CHECK (status IN ('PROCESSING', 'PUBLISHED', 'DELETED'))
);

CREATE INDEX idx_posts_author_created ON posts (author_id, created_at DESC);

--changeset dev:posts-002-create-outbox-events
-- aggregate_id is the post id; deliberately no FK so the outbox can outlive deleted posts
CREATE TABLE outbox_events (
    id           uuid        PRIMARY KEY,
    aggregate_id uuid        NOT NULL,
    type         varchar(50) NOT NULL,
    payload      jsonb       NOT NULL,
    published    boolean     NOT NULL DEFAULT false,
    created_at   timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX idx_outbox_unpublished ON outbox_events (created_at) WHERE published = false;
