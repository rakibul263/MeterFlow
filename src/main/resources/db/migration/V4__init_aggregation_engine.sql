-- Phase 4 Migration: Usage Aggregation Engine, Distinct Value Sets,
-- Event Processing Idempotency & Traceability, Revisions, Runs, and Checkpoints.

CREATE TABLE IF NOT EXISTS usage_aggregations (
    id                      UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    customer_id             UUID            NOT NULL,
    metric_definition_id    UUID            NOT NULL,
    granularity             VARCHAR(20)     NOT NULL,
    window_start            TIMESTAMPTZ     NOT NULL,
    window_end              TIMESTAMPTZ     NOT NULL,
    aggregation_type        VARCHAR(20)     NOT NULL,
    aggregated_value        NUMERIC(24,6),
    latest_value_text       VARCHAR(512),
    latest_value_type       VARCHAR(20),
    event_count             BIGINT          NOT NULL DEFAULT 0,
    first_event_timestamp   TIMESTAMPTZ,
    last_event_timestamp    TIMESTAMPTZ,
    latest_event_timestamp  TIMESTAMPTZ,
    latest_event_id         UUID,
    result_revision         BIGINT          NOT NULL DEFAULT 1,
    source_version          BIGINT          NOT NULL DEFAULT 0,
    applied_filters_snapshot JSONB          NOT NULL DEFAULT '[]'::jsonb,
    calculated_at           TIMESTAMPTZ     NOT NULL,
    version                 BIGINT          NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ     NOT NULL,
    updated_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_usage_aggregations PRIMARY KEY (id),
    CONSTRAINT fk_usage_agg_metric FOREIGN KEY (metric_definition_id)
        REFERENCES metric_definitions (id),
    CONSTRAINT uq_usage_agg_identity UNIQUE (
        organization_id,
        customer_id,
        metric_definition_id,
        granularity,
        window_start,
        window_end,
        aggregation_type
    ),
    CONSTRAINT chk_usage_agg_granularity CHECK (granularity IN ('HOURLY', 'DAILY', 'MONTHLY', 'CUSTOM')),
    CONSTRAINT chk_usage_agg_type CHECK (aggregation_type IN ('SUM', 'COUNT', 'MAXIMUM', 'UNIQUE_COUNT', 'LATEST_VALUE')),
    CONSTRAINT chk_usage_agg_window CHECK (window_end > window_start),
    CONSTRAINT chk_usage_agg_event_count CHECK (event_count >= 0),
    CONSTRAINT chk_usage_agg_revision CHECK (result_revision >= 1),
    CONSTRAINT chk_usage_agg_latest_type CHECK (latest_value_type IS NULL OR latest_value_type IN ('NUMBER', 'STRING', 'BOOLEAN'))
);

CREATE INDEX IF NOT EXISTS idx_usage_agg_org_cust_window
    ON usage_aggregations (organization_id, customer_id, granularity, window_start, window_end);

CREATE INDEX IF NOT EXISTS idx_usage_agg_org_metric_window
    ON usage_aggregations (organization_id, metric_definition_id, window_start DESC);

CREATE TABLE IF NOT EXISTS usage_aggregation_distinct_values (
    aggregation_id      UUID            NOT NULL,
    distinct_key_hash   VARCHAR(64)     NOT NULL,
    raw_value_type      VARCHAR(20)     NOT NULL,
    raw_distinct_value  VARCHAR(512)    NOT NULL,
    created_at          TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_usage_agg_distinct PRIMARY KEY (aggregation_id, distinct_key_hash),
    CONSTRAINT fk_usage_agg_distinct_parent FOREIGN KEY (aggregation_id)
        REFERENCES usage_aggregations (id) ON DELETE CASCADE,
    CONSTRAINT chk_usage_agg_distinct_type CHECK (raw_value_type IN ('NUMBER', 'STRING', 'BOOLEAN'))
);

CREATE TABLE IF NOT EXISTS aggregation_event_processing (
    id                      UUID            NOT NULL,
    aggregation_id          UUID            NOT NULL,
    usage_event_id          UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    metric_definition_id    UUID            NOT NULL,
    event_timestamp         TIMESTAMPTZ     NOT NULL,
    contribution_status     VARCHAR(30)     NOT NULL,
    contributed_value       NUMERIC(24,6),
    applied_at_revision     BIGINT          NOT NULL,
    processed_at            TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_agg_event_processing PRIMARY KEY (id),
    CONSTRAINT fk_agg_proc_agg FOREIGN KEY (aggregation_id)
        REFERENCES usage_aggregations (id) ON DELETE CASCADE,
    CONSTRAINT fk_agg_proc_event FOREIGN KEY (usage_event_id)
        REFERENCES usage_events (id),
    CONSTRAINT uq_agg_event_proc_scope UNIQUE (aggregation_id, usage_event_id),
    CONSTRAINT chk_agg_proc_status CHECK (
        contribution_status IN ('APPLIED', 'LATE_APPLIED', 'FILTERED_OUT', 'SKIPPED_NO_VALUE', 'BEYOND_GRACE_IGNORED')
    )
);

CREATE INDEX IF NOT EXISTS idx_agg_event_proc_trace
    ON aggregation_event_processing (aggregation_id, contribution_status, event_timestamp DESC, usage_event_id DESC);

CREATE INDEX IF NOT EXISTS idx_agg_event_proc_event
    ON aggregation_event_processing (usage_event_id);

CREATE TABLE IF NOT EXISTS aggregation_revisions (
    id                      UUID            NOT NULL,
    aggregation_id          UUID            NOT NULL,
    revision_number         BIGINT          NOT NULL,
    reason                  VARCHAR(40)     NOT NULL,
    previous_value          NUMERIC(24,6),
    new_value               NUMERIC(24,6),
    previous_event_count    BIGINT,
    new_event_count         BIGINT          NOT NULL,
    trigger_event_id        UUID,
    run_id                  UUID,
    created_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_agg_revisions PRIMARY KEY (id),
    CONSTRAINT fk_agg_rev_agg FOREIGN KEY (aggregation_id)
        REFERENCES usage_aggregations (id) ON DELETE CASCADE,
    CONSTRAINT uq_agg_revision_number UNIQUE (aggregation_id, revision_number),
    CONSTRAINT chk_agg_rev_reason CHECK (
        reason IN ('INITIAL_INGESTION', 'INCREMENTAL_UPDATE', 'LATE_EVENT_CORRECTION', 'RECOMPUTATION', 'RECONCILIATION_CORRECTION')
    )
);

CREATE TABLE IF NOT EXISTS aggregation_runs (
    id                      UUID            NOT NULL,
    organization_id         UUID,
    run_type                VARCHAR(30)     NOT NULL,
    status                  VARCHAR(30)     NOT NULL,
    target_customer_id      UUID,
    target_metric_id        UUID,
    granularity             VARCHAR(20),
    window_start            TIMESTAMPTZ,
    window_end              TIMESTAMPTZ,
    events_processed        BIGINT          NOT NULL DEFAULT 0,
    events_skipped          BIGINT          NOT NULL DEFAULT 0,
    events_corrected        BIGINT          NOT NULL DEFAULT 0,
    mismatch_count          BIGINT          NOT NULL DEFAULT 0,
    mismatch_details        JSONB           NOT NULL DEFAULT '[]'::jsonb,
    checkpoint_event_ts     TIMESTAMPTZ,
    checkpoint_event_id     UUID,
    failure_reason          VARCHAR(1000),
    started_at              TIMESTAMPTZ     NOT NULL,
    completed_at            TIMESTAMPTZ,
    version                 BIGINT          NOT NULL DEFAULT 0,
    CONSTRAINT pk_agg_runs PRIMARY KEY (id),
    CONSTRAINT chk_agg_run_type CHECK (run_type IN ('INCREMENTAL_CATCHUP', 'RECOMPUTATION', 'RECONCILIATION')),
    CONSTRAINT chk_agg_run_status CHECK (status IN ('RUNNING', 'COMPLETED', 'COMPLETED_WITH_MISMATCHES', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS idx_agg_runs_org_started
    ON aggregation_runs (organization_id, started_at DESC);

CREATE TABLE IF NOT EXISTS aggregation_checkpoints (
    checkpoint_key          VARCHAR(120)    NOT NULL,
    last_event_timestamp    TIMESTAMPTZ,
    last_event_id           UUID,
    last_run_id             UUID,
    updated_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_agg_checkpoints PRIMARY KEY (checkpoint_key)
);
