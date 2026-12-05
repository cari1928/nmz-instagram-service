--liquibase formatted sql

--changeset dev:media-001-create-media
CREATE TABLE media (
    id           uuid        PRIMARY KEY,
    owner_id     uuid        NOT NULL REFERENCES users (id),
    s3_key       text        NOT NULL,
    content_type varchar(50) NOT NULL,
    size_bytes   bigint,
    status       varchar(20) NOT NULL,
    renditions   jsonb,
    created_at   timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_media_status CHECK (status IN ('UPLOADING', 'PROCESSING', 'READY', 'FAILED'))
);

--changeset dev:media-002-add-users-avatar-fk
ALTER TABLE users
    ADD CONSTRAINT fk_users_avatar_media FOREIGN KEY (avatar_media_id) REFERENCES media (id);
