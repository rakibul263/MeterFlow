-- Phase 11 Migration: Webhooks Delivery Subsystem & Historical Pricing Simulation Persistence

-- ============================================================================
-- 1. Webhook Endpoints, Subscriptions & Encrypted Signing Secrets
-- ============================================================================

CREATE TABLE IF NOT EXISTS webhook_endpoints (
    id                  UUID            NOT NULL,
    organization_id     UUID            NOT NULL,
    customer_id         UUID,
    url                 VARCHAR(500)    NOT NULL,
    description         VARCHAR(255),
    active              BOOLEAN         NOT NULL DEFAULT TRUE,
    last_succeeded_at   TIMESTAMPTZ,
    last_failed_at      TIMESTAMPTZ,
    deactivated_at      TIMESTAMPTZ,
    version             BIGINT          NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ     NOT NULL,
    updated_at          TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_webhook_endpoints PRIMARY KEY (id)
);

CREATE INDEX IF NOT EXISTS idx_wh_ep_org_active
    ON webhook_endpoints (organization_id, active, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_wh_ep_org_cust_active
    ON webhook_endpoints (organization_id, customer_id, active);

CREATE TABLE IF NOT EXISTS webhook_endpoint_event_subscriptions (
    id                      UUID        NOT NULL,
    webhook_endpoint_id     UUID        NOT NULL,
    organization_id         UUID        NOT NULL,
    event_type              VARCHAR(60) NOT NULL,
    created_at              TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_webhook_ep_event_subs PRIMARY KEY (id),
    CONSTRAINT fk_wh_sub_ep FOREIGN KEY (webhook_endpoint_id)
        REFERENCES webhook_endpoints (id) ON DELETE CASCADE,
    CONSTRAINT uq_wh_ep_sub_event UNIQUE (webhook_endpoint_id, event_type),
    CONSTRAINT chk_wh_sub_event_type CHECK (
        event_type IN ('invoice.finalised', 'payment.failed', 'usage.threshold_reached')
    )
);

CREATE INDEX IF NOT EXISTS idx_wh_ep_sub_org_event
    ON webhook_endpoint_event_subscriptions (organization_id, event_type);

CREATE TABLE IF NOT EXISTS webhook_endpoint_secrets (
    id                      UUID        NOT NULL,
    webhook_endpoint_id     UUID        NOT NULL,
    organization_id         UUID        NOT NULL,
    secret_version          INTEGER     NOT NULL,
    key_prefix              VARCHAR(24) NOT NULL,
    encrypted_secret        TEXT        NOT NULL,
    status                  VARCHAR(20) NOT NULL,
    grace_expires_at        TIMESTAMPTZ,
    revoked_at              TIMESTAMPTZ,
    created_at              TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_webhook_ep_secrets PRIMARY KEY (id),
    CONSTRAINT fk_wh_sec_ep FOREIGN KEY (webhook_endpoint_id)
        REFERENCES webhook_endpoints (id) ON DELETE CASCADE,
    CONSTRAINT uq_wh_secret_ep_ver UNIQUE (webhook_endpoint_id, secret_version),
    CONSTRAINT chk_wh_sec_ver_pos CHECK (secret_version >= 1),
    CONSTRAINT chk_wh_sec_status CHECK (status IN ('ACTIVE', 'GRACE', 'REVOKED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_wh_one_active_secret
    ON webhook_endpoint_secrets (webhook_endpoint_id)
    WHERE status = 'ACTIVE';

CREATE INDEX IF NOT EXISTS idx_wh_sec_ep_status
    ON webhook_endpoint_secrets (webhook_endpoint_id, status, secret_version DESC);

-- ============================================================================
-- 2. Immutable Webhook Events, Durable Deliveries, Attempts & Manual Replays
-- ============================================================================

CREATE TABLE IF NOT EXISTS webhook_events (
    id                  UUID        NOT NULL,
    organization_id     UUID        NOT NULL,
    customer_id         UUID,
    source_event_id     UUID        NOT NULL,
    event_type          VARCHAR(60) NOT NULL,
    api_version         VARCHAR(20) NOT NULL,
    resource_id         UUID        NOT NULL,
    raw_payload         TEXT        NOT NULL,
    payload             JSONB       NOT NULL,
    occurred_at         TIMESTAMPTZ NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_webhook_events PRIMARY KEY (id),
    CONSTRAINT uq_wh_event_org_src_type UNIQUE (organization_id, source_event_id, event_type),
    CONSTRAINT chk_wh_ev_type CHECK (
        event_type IN ('invoice.finalised', 'payment.failed', 'usage.threshold_reached')
    )
);

CREATE INDEX IF NOT EXISTS idx_wh_events_org_ts
    ON webhook_events (organization_id, occurred_at DESC);

CREATE TABLE IF NOT EXISTS webhook_deliveries (
    id                      UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    webhook_event_id        UUID            NOT NULL,
    webhook_endpoint_id     UUID            NOT NULL,
    signing_secret_id       UUID            NOT NULL,
    event_type              VARCHAR(60)     NOT NULL,
    status                  VARCHAR(25)     NOT NULL,
    attempt_count           INTEGER         NOT NULL DEFAULT 0,
    next_retry_at           TIMESTAMPTZ,
    processing_started_at   TIMESTAMPTZ,
    lease_expires_at        TIMESTAMPTZ,
    last_attempt_at         TIMESTAMPTZ,
    last_http_status        INTEGER,
    last_failure_category   VARCHAR(40),
    last_failure_reason     VARCHAR(500),
    succeeded_at            TIMESTAMPTZ,
    version                 BIGINT          NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ     NOT NULL,
    updated_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_webhook_deliveries PRIMARY KEY (id),
    CONSTRAINT fk_wh_deliv_ev FOREIGN KEY (webhook_event_id)
        REFERENCES webhook_events (id) ON DELETE CASCADE,
    CONSTRAINT fk_wh_deliv_ep FOREIGN KEY (webhook_endpoint_id)
        REFERENCES webhook_endpoints (id),
    CONSTRAINT fk_wh_deliv_sec FOREIGN KEY (signing_secret_id)
        REFERENCES webhook_endpoint_secrets (id),
    CONSTRAINT uq_wh_delivery_event_endpoint UNIQUE (webhook_event_id, webhook_endpoint_id),
    CONSTRAINT chk_wh_deliv_status CHECK (
        status IN ('PENDING', 'PROCESSING', 'SUCCEEDED', 'RETRY_SCHEDULED', 'FAILED_PERMANENTLY', 'CANCELLED')
    ),
    CONSTRAINT chk_wh_deliv_attempts_non_neg CHECK (attempt_count >= 0)
);

CREATE INDEX IF NOT EXISTS idx_wh_deliv_due
    ON webhook_deliveries (next_retry_at ASC, id ASC)
    WHERE status IN ('PENDING', 'RETRY_SCHEDULED');

CREATE INDEX IF NOT EXISTS idx_wh_deliv_stale
    ON webhook_deliveries (lease_expires_at ASC, id ASC)
    WHERE status = 'PROCESSING';

CREATE INDEX IF NOT EXISTS idx_wh_deliv_org_status_ts
    ON webhook_deliveries (organization_id, status, created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_wh_deliv_ep_ts
    ON webhook_deliveries (webhook_endpoint_id, created_at DESC, id DESC);

CREATE TABLE IF NOT EXISTS webhook_delivery_attempts (
    id                      UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    webhook_delivery_id     UUID            NOT NULL,
    attempt_number          INTEGER         NOT NULL,
    trigger_type            VARCHAR(25)     NOT NULL,
    secret_version_used     INTEGER         NOT NULL,
    signed_timestamp        BIGINT          NOT NULL,
    signature_header        VARCHAR(160)    NOT NULL,
    http_status             INTEGER,
    duration_ms             INTEGER,
    response_excerpt        VARCHAR(4096),
    failure_category        VARCHAR(40)     NOT NULL,
    retry_decision          VARCHAR(30)     NOT NULL,
    next_retry_at           TIMESTAMPTZ,
    requested_at            TIMESTAMPTZ     NOT NULL,
    responded_at            TIMESTAMPTZ,
    CONSTRAINT pk_webhook_deliv_attempts PRIMARY KEY (id),
    CONSTRAINT fk_wh_att_deliv FOREIGN KEY (webhook_delivery_id)
        REFERENCES webhook_deliveries (id) ON DELETE CASCADE,
    CONSTRAINT uq_wh_deliv_attempt_num UNIQUE (webhook_delivery_id, attempt_number),
    CONSTRAINT chk_wh_att_num_pos CHECK (attempt_number >= 1),
    CONSTRAINT chk_wh_att_trigger CHECK (
        trigger_type IN ('AUTOMATIC', 'BACKOFF_RETRY', 'MANUAL_REPLAY')
    ),
    CONSTRAINT chk_wh_att_dur_non_neg CHECK (duration_ms IS NULL OR duration_ms >= 0)
);

CREATE INDEX IF NOT EXISTS idx_wh_attempts_deliv
    ON webhook_delivery_attempts (webhook_delivery_id, attempt_number DESC);

CREATE TABLE IF NOT EXISTS webhook_replay_records (
    id                      UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    webhook_delivery_id     UUID            NOT NULL,
    webhook_event_id        UUID            NOT NULL,
    attempt_id              UUID,
    requested_by_user_id    UUID,
    requested_by_identity   VARCHAR(120)    NOT NULL,
    reason                  VARCHAR(500)    NOT NULL,
    idempotency_key         VARCHAR(128),
    requested_at            TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_webhook_replay_records PRIMARY KEY (id),
    CONSTRAINT fk_wh_rep_deliv FOREIGN KEY (webhook_delivery_id)
        REFERENCES webhook_deliveries (id) ON DELETE CASCADE
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_wh_replay_org_idem
    ON webhook_replay_records (organization_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_wh_replay_deliv_ts
    ON webhook_replay_records (webhook_delivery_id, requested_at DESC);

-- ============================================================================
-- 3. Historical Pricing Simulation Records & Explainable Line Comparisons
-- ============================================================================

CREATE TABLE IF NOT EXISTS pricing_simulations (
    id                              UUID            NOT NULL,
    organization_id                 UUID            NOT NULL,
    customer_id                     UUID            NOT NULL,
    subscription_id                 UUID,
    subscription_period_id          UUID,
    original_invoice_id             UUID,
    parent_simulation_id            UUID,
    billing_period_start            TIMESTAMPTZ     NOT NULL,
    billing_period_end              TIMESTAMPTZ     NOT NULL,
    granularity                     VARCHAR(20)     NOT NULL,
    original_plan_id                UUID,
    original_plan_version_id        UUID,
    alternative_plan_id             UUID            NOT NULL,
    alternative_plan_version_id     UUID            NOT NULL,
    currency                        VARCHAR(3)      NOT NULL,
    comparison_basis                VARCHAR(40)     NOT NULL,
    tax_comparable                  BOOLEAN         NOT NULL DEFAULT FALSE,
    revision_drift_detected         BOOLEAN         NOT NULL DEFAULT FALSE,
    source_aggregation_revisions    JSONB           NOT NULL DEFAULT '{}'::jsonb,
    original_usage_amount           NUMERIC(19,4)   NOT NULL,
    original_recurring_amount       NUMERIC(19,4)   NOT NULL,
    original_comparable_subtotal    NUMERIC(19,4)   NOT NULL,
    original_tax_amount             NUMERIC(19,4)   NOT NULL DEFAULT 0,
    original_proration_excluded     NUMERIC(19,4)   NOT NULL DEFAULT 0,
    original_invoice_grand_total    NUMERIC(19,4),
    simulated_usage_amount          NUMERIC(19,4)   NOT NULL,
    simulated_recurring_amount      NUMERIC(19,4)   NOT NULL,
    simulated_comparable_subtotal   NUMERIC(19,4)   NOT NULL,
    simulated_tax_amount            NUMERIC(19,4)   NOT NULL DEFAULT 0,
    simulated_total_comparable      NUMERIC(19,4)   NOT NULL,
    difference_amount               NUMERIC(19,4)   NOT NULL,
    difference_percentage           NUMERIC(12,4),
    calculation_engine_version      VARCHAR(40)     NOT NULL,
    status                          VARCHAR(20)     NOT NULL,
    error_summary                   VARCHAR(500),
    explanation_summary             JSONB           NOT NULL DEFAULT '{}'::jsonb,
    notes                           VARCHAR(500),
    created_by_user_id              UUID,
    created_by_identity             VARCHAR(120)    NOT NULL,
    created_at                      TIMESTAMPTZ     NOT NULL,
    completed_at                    TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_pricing_simulations PRIMARY KEY (id),
    CONSTRAINT fk_psim_alt_ver FOREIGN KEY (alternative_plan_version_id)
        REFERENCES pricing_plan_versions (id),
    CONSTRAINT chk_psim_window CHECK (billing_period_end > billing_period_start),
    CONSTRAINT chk_psim_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_psim_status CHECK (status IN ('COMPLETED', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS idx_psim_org_cust_ts
    ON pricing_simulations (organization_id, customer_id, created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_psim_org_inv
    ON pricing_simulations (organization_id, original_invoice_id, created_at DESC);

CREATE TABLE IF NOT EXISTS pricing_simulation_lines (
    id                              UUID            NOT NULL,
    simulation_id                   UUID            NOT NULL,
    organization_id                 UUID            NOT NULL,
    line_number                     INTEGER         NOT NULL,
    bucket_key                      VARCHAR(120)    NOT NULL,
    metric_id                       UUID,
    metric_code                     VARCHAR(100),
    metric_name                     VARCHAR(150),
    usage_aggregation_id            UUID,
    original_aggregation_revision   BIGINT,
    simulated_aggregation_revision  BIGINT,
    aggregated_quantity             NUMERIC(24,6),
    original_component_name         VARCHAR(150),
    original_charge_type            VARCHAR(40),
    original_rule_summary           VARCHAR(500),
    original_amount                 NUMERIC(19,4)   NOT NULL,
    alternative_component_name      VARCHAR(150),
    alternative_charge_type         VARCHAR(40),
    alternative_rule_summary        VARCHAR(500),
    alternative_amount              NUMERIC(19,4)   NOT NULL,
    difference_amount               NUMERIC(19,4)   NOT NULL,
    currency                        VARCHAR(3)      NOT NULL,
    explanation_reason              VARCHAR(500)    NOT NULL,
    line_metadata                   JSONB           NOT NULL DEFAULT '{}'::jsonb,
    CONSTRAINT pk_pricing_simulation_lines PRIMARY KEY (id),
    CONSTRAINT fk_psiml_sim FOREIGN KEY (simulation_id)
        REFERENCES pricing_simulations (id) ON DELETE CASCADE,
    CONSTRAINT uq_psiml_sim_num UNIQUE (simulation_id, line_number),
    CONSTRAINT chk_psiml_num_pos CHECK (line_number >= 1),
    CONSTRAINT chk_psiml_currency CHECK (currency IN ('BDT', 'USD'))
);

CREATE INDEX IF NOT EXISTS idx_psiml_sim_num
    ON pricing_simulation_lines (simulation_id, line_number ASC);
