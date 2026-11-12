-- V1: initial schema for the short_link table.
-- See docs/architecture.md §4.

CREATE SEQUENCE short_link_id_seq INCREMENT 1;

CREATE TABLE short_link (
    id         BIGINT        PRIMARY KEY DEFAULT nextval('short_link_id_seq'),
    url        VARCHAR(2048) NOT NULL,
    created_at TIMESTAMPTZ   NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ   NULL,
    deleted_at TIMESTAMPTZ   NULL,
    CONSTRAINT chk_short_link_expires_after_creation
        CHECK (expires_at IS NULL OR expires_at > created_at)
);

ALTER SEQUENCE short_link_id_seq OWNED BY short_link.id;
