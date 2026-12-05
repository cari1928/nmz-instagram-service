--liquibase formatted sql

--changeset dev:users-001-create-users
CREATE TABLE users (
    id              uuid         PRIMARY KEY,
    username        varchar(30)  NOT NULL,
    email           varchar(255) NOT NULL,
    password_hash   varchar(100) NOT NULL,
    full_name       varchar(100),
    bio             varchar(150),
    -- FK to media is added in the media changelog (circular reference)
    avatar_media_id uuid,
    follower_count  int          NOT NULL DEFAULT 0,
    following_count int          NOT NULL DEFAULT 0,
    is_celebrity    boolean      NOT NULL DEFAULT false,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uq_users_username UNIQUE (username),
    CONSTRAINT uq_users_email UNIQUE (email)
);

--changeset dev:users-002-create-follows
CREATE TABLE follows (
    follower_id uuid        NOT NULL REFERENCES users (id),
    followee_id uuid        NOT NULL REFERENCES users (id),
    created_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_follows PRIMARY KEY (follower_id, followee_id),
    CONSTRAINT ck_follows_no_self CHECK (follower_id <> followee_id)
);

CREATE INDEX idx_follows_followee_follower ON follows (followee_id, follower_id);

--changeset dev:users-003-seed-users context:dev
INSERT INTO users (id, username, email, password_hash, full_name, follower_count, following_count) VALUES
    ('00000000-0000-4000-8000-000000000001', 'ann',  'ann@example.com',  '$2a$10$kUO.c3fkZwEmVJi61ehti./ZOuir5g0.T.gJhzygKm4uolDI0JxTi', 'Ann',  4, 1),
    ('00000000-0000-4000-8000-000000000002', 'bob',  'bob@example.com',  '$2a$10$kUO.c3fkZwEmVJi61ehti./ZOuir5g0.T.gJhzygKm4uolDI0JxTi', 'Bob',  1, 2),
    ('00000000-0000-4000-8000-000000000003', 'cara', 'cara@example.com', '$2a$10$kUO.c3fkZwEmVJi61ehti./ZOuir5g0.T.gJhzygKm4uolDI0JxTi', 'Cara', 1, 1),
    ('00000000-0000-4000-8000-000000000004', 'dan',  'dan@example.com',  '$2a$10$kUO.c3fkZwEmVJi61ehti./ZOuir5g0.T.gJhzygKm4uolDI0JxTi', 'Dan',  0, 1),
    ('00000000-0000-4000-8000-000000000005', 'eve',  'eve@example.com',  '$2a$10$kUO.c3fkZwEmVJi61ehti./ZOuir5g0.T.gJhzygKm4uolDI0JxTi', 'Eve',  0, 0),
    ('00000000-0000-4000-8000-000000000006', 'finn', 'finn@example.com', '$2a$10$kUO.c3fkZwEmVJi61ehti./ZOuir5g0.T.gJhzygKm4uolDI0JxTi', 'Finn', 0, 1);

--changeset dev:users-004-seed-follows context:dev
INSERT INTO follows (follower_id, followee_id) VALUES
    ('00000000-0000-4000-8000-000000000002', '00000000-0000-4000-8000-000000000001'), -- bob  -> ann
    ('00000000-0000-4000-8000-000000000003', '00000000-0000-4000-8000-000000000001'), -- cara -> ann
    ('00000000-0000-4000-8000-000000000004', '00000000-0000-4000-8000-000000000001'), -- dan  -> ann
    ('00000000-0000-4000-8000-000000000006', '00000000-0000-4000-8000-000000000001'), -- finn -> ann
    ('00000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000002'), -- ann  -> bob
    ('00000000-0000-4000-8000-000000000002', '00000000-0000-4000-8000-000000000003'); -- bob  -> cara
