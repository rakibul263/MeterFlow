-- Phase 1 Infrastructure Migration
-- Creates Spring Modulith's transactional event publication registry required for Hibernate schema validation.
-- Business domain tables are intentionally deferred to Phases 2-11 per module ownership boundaries.

CREATE TABLE IF NOT EXISTS event_publication (
    id                      UUID            NOT NULL,
    completion_date         TIMESTAMPTZ,
    event_type              VARCHAR(512)    NOT NULL,
    listener_id             VARCHAR(512)    NOT NULL,
    publication_date        TIMESTAMPTZ     NOT NULL,
    serialized_event        TEXT            NOT NULL,
    status                  VARCHAR(20),
    completion_attempts     INTEGER,
    last_resubmission_date  TIMESTAMPTZ,
    CONSTRAINT pk_event_publication PRIMARY KEY (id)
);

CREATE INDEX IF NOT EXISTS idx_event_publication_listener_serialized
    ON event_publication (listener_id, serialized_event);

CREATE INDEX IF NOT EXISTS idx_event_publication_completion_date
    ON event_publication (completion_date);
