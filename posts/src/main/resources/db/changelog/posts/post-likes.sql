--liquibase formatted sql

--changeset dev:posts-003-add-like-count
ALTER TABLE posts ADD COLUMN like_count int NOT NULL DEFAULT 0;
ALTER TABLE posts ADD CONSTRAINT ck_posts_like_count CHECK (like_count >= 0);

--changeset dev:posts-004-create-post-likes
-- Soft delete: an unlike sets deleted_at, a re-like clears it. The unique constraint also covers soft-deleted rows.
CREATE TABLE post_likes (
    post_id    uuid        NOT NULL REFERENCES posts (id),
    user_id    uuid        NOT NULL REFERENCES users (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    deleted_at timestamptz,
    CONSTRAINT uq_post_likes UNIQUE (post_id, user_id)
);
