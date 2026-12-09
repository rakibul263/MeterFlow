-- Phase 3 Migration: Billable Metric Catalogue, Metric Filters, Usage Event Batches,
-- Immutable Usage Events Ledger, and Transactional Outbox Events.

CREATE TABLE IF NOT EXISTS metric_definitions (
    id                  UUID            NOT NULL,
    organization_id     UUID            NOT NULL,
    code                VARCHAR(100)    NOT NULL,
    source_metric_code  VARCHAR(100)    NOT NULL,
    name                VARCHAR(150)    NOT NULL,
    description         VARCHAR(500),
    unit                VARCHAR(50)     NOT NULL,
    aggregation_type    VARCHAR(20)     NOT NULL,
    event_property      VARCHAR(100),
    event_property_type VARCHAR(20),
    status              VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE',
    active              BOOLEAN         NOT NULL DEFAULT TRUE,
    metadata            JSONB           NOT NULL DEFAULT '{}'::jsonb,
    version             BIGINT          NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ     NOT NULL,
    updated_at          TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_metric_definitions PRIMARY KEY (id),
    CONSTRAINT uq_metric_definitions_org_code UNIQUE (organization_id, code),
    CONSTRAINT chk_metric_agg_type CHECK (aggregation_type IN ('SUM', 'COUNT', 'MAXIMUM', 'UNIQUE_COUNT', 'LATEST_VALUE')),
    CONSTRAINT chk_metric_prop_type CHECK (event_property_type IS NULL OR event_property_type IN ('NUMBER', 'STRING', 'BOOLEAN')),
    CONSTRAINT chk_metric_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

CREATE INDEX IF NOT EXISTS idx_metric_definitions_org_status
    ON metric_definitions (organization_id, status);

CREATE INDEX IF NOT EXISTS idx_metric_definitions_org_source_active
    ON metric_definitions (organization_id, source_metric_code, active);

CREATE TABLE IF NOT EXISTS metric_filters (
    id                      UUID            NOT NULL,
    metric_definition_id    UUID            NOT NULL,
    property_name           VARCHAR(100)    NOT NULL,
    property_type           VARCHAR(20)     NOT NULL,
    operator                VARCHAR(30)     NOT NULL,
    filter_value            JSONB           NOT NULL,
    created_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_metric_filters PRIMARY KEY (id),
    CONSTRAINT fk_metric_filters_metric FOREIGN KEY (metric_definition_id)
        REFERENCES metric_definitions (id) ON DELETE CASCADE,
    CONSTRAINT chk_metric_filter_prop_type CHECK (property_type IN ('STRING', 'NUMBER', 'BOOLEAN')),
    CONSTRAINT chk_metric_filter_operator CHECK (
        operator IN ('EQUALS', 'NOT_EQUALS', 'IN', 'GREATER_THAN', 'GREATER_THAN_OR_EQUAL', 'LESS_THAN', 'LESS_THAN_OR_EQUAL')
    )
);

CREATE INDEX IF NOT EXISTS idx_metric_filters_metric_id
    ON metric_filters (metric_definition_id);

CREATE TABLE IF NOT EXISTS usage_event_batches (
    id              UUID            NOT NULL,
    organization_id UUID            NOT NULL,
    actor_user_id   UUID            NOT NULL,
    received_count  INTEGER         NOT NULL,
    accepted_count  INTEGER         NOT NULL,
    duplicate_count INTEGER         NOT NULL,
    conflict_count  INTEGER         NOT NULL,
    rejected_count  INTEGER         NOT NULL,
    status          VARCHAR(30)     NOT NULL,
    correlation_id  VARCHAR(64),
    created_at      TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_usage_event_batches PRIMARY KEY (id),
    CONSTRAINT chk_usage_batch_status CHECK (status IN ('ACCEPTED', 'PARTIALLY_ACCEPTED', 'REJECTED'))
);

CREATE INDEX IF NOT EXISTS idx_usage_event_batches_org_ts
    ON usage_event_batches (organization_id, created_at DESC);

CREATE TABLE IF NOT EXISTS usage_events (
    id                      UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    customer_id             UUID            NOT NULL,
    metric_id               UUID            NOT NULL,
    metric_code_snapshot    VARCHAR(100)    NOT NULL,
    batch_id                UUID            NOT NULL,
    quantity                NUMERIC(24,6)   NOT NULL,
    event_timestamp         TIMESTAMPTZ     NOT NULL,
    ingested_at             TIMESTAMPTZ     NOT NULL,
    idempotency_key         VARCHAR(128)    NOT NULL,
    payload_hash            VARCHAR(64)     NOT NULL,
    properties              JSONB           NOT NULL DEFAULT '{}'::jsonb,
    ingestion_status        VARCHAR(30)     NOT NULL DEFAULT 'ACCEPTED',
    late_arrival_status     VARCHAR(30)     NOT NULL,
    processing_status       VARCHAR(30)     NOT NULL DEFAULT 'PENDING',
    schema_version          INTEGER         NOT NULL DEFAULT 1,
    created_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_usage_events PRIMARY KEY (id),
    CONSTRAINT fk_usage_events_metric FOREIGN KEY (metric_id)
        REFERENCES metric_definitions (id),
    CONSTRAINT uq_usage_events_org_idempotency UNIQUE (organization_id, idempotency_key),
    CONSTRAINT chk_usage_events_qty_non_negative CHECK (quantity >= 0),
    CONSTRAINT chk_usage_events_late_status CHECK (
        late_arrival_status IN ('ON_TIME', 'LATE_WITHIN_GRACE', 'BEYOND_GRACE_WINDOW', 'PENDING_PERIOD_RESOLUTION')
    ),
    CONSTRAINT chk_usage_events_proc_status CHECK (
        processing_status IN ('PENDING', 'PROCESSED', 'LATE_ADJUSTMENT', 'EXPIRED_BEYOND_GRACE', 'FAILED')
    )
);

CREATE INDEX IF NOT EXISTS idx_usage_events_org_customer_metric_ts
    ON usage_events (organization_id, customer_id, metric_code_snapshot, event_timestamp DESC);

CREATE INDEX IF NOT EXISTS idx_usage_events_pending
    ON usage_events (ingested_at)
    WHERE processing_status = 'PENDING';

CREATE INDEX IF NOT EXISTS idx_usage_events_late_adj
    ON usage_events (organization_id, customer_id, event_timestamp)
    WHERE processing_status IN ('LATE_ADJUSTMENT', 'EXPIRED_BEYOND_GRACE');

CREATE TABLE IF NOT EXISTS outbox_events (
    id              UUID            NOT NULL,
    aggregate_type  VARCHAR(50)     NOT NULL,
    aggregate_id    UUID            NOT NULL,
    event_type      VARCHAR(80)     NOT NULL,
    payload         JSONB           NOT NULL,
    correlation_id  VARCHAR(64),
    status          VARCHAR(20)     NOT NULL DEFAULT 'PENDING',
    retry_count     INTEGER         NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ     NOT NULL,
    created_at      TIMESTAMPTZ     NOT NULL,
    published_at    TIMESTAMPTZ,
    CONSTRAINT pk_outbox_events PRIMARY KEY (id),
    CONSTRAINT chk_outbox_status CHECK (status IN ('PENDING', 'PROCESSING', 'PUBLISHED', 'DEAD_LETTER'))
);

CREATE INDEX IF NOT EXISTS idx_outbox_pending
    ON outbox_events (next_attempt_at, id)
    WHERE status = 'PENDING';

