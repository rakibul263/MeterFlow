-- Phase 9 Migration: Live Spend Snapshots, Configurable Customer Budgets,
-- Durable Threshold Alert Deduplication, and In-App Customer Notifications.

-- ============================================================================
-- 1. Customer Budgets & Threshold Configuration
-- ============================================================================

CREATE TABLE IF NOT EXISTS customer_budgets (
    id                  UUID            NOT NULL,
    organization_id     UUID            NOT NULL,
    customer_id         UUID            NOT NULL,
    subscription_id     UUID,
    metric_id           UUID,
    scope               VARCHAR(20)     NOT NULL,
    name                VARCHAR(150)    NOT NULL,
    budget_amount       NUMERIC(19,4)   NOT NULL,
    currency            VARCHAR(3)      NOT NULL,
    period_type         VARCHAR(30)     NOT NULL DEFAULT 'BILLING_PERIOD',
    thresholds_json     JSONB           NOT NULL DEFAULT '[50, 80, 100]'::jsonb,
    active              BOOLEAN         NOT NULL DEFAULT TRUE,
    status              VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE',
    idempotency_key     VARCHAR(128),
    version             BIGINT          NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ     NOT NULL,
    updated_at          TIMESTAMPTZ     NOT NULL,
    deactivated_at      TIMESTAMPTZ,
    CONSTRAINT pk_customer_budgets PRIMARY KEY (id),
    CONSTRAINT chk_cb_scope CHECK (scope IN ('CUSTOMER', 'SUBSCRIPTION', 'METRIC')),
    CONSTRAINT chk_cb_amount_pos CHECK (budget_amount > 0),
    CONSTRAINT chk_cb_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_cb_period_type CHECK (period_type IN ('BILLING_PERIOD', 'MONTHLY')),
    CONSTRAINT chk_cb_status CHECK (status IN ('ACTIVE', 'DEACTIVATED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_cb_org_idem
    ON customer_budgets (organization_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_cb_org_cust_active
    ON customer_budgets (organization_id, customer_id, active);

CREATE INDEX IF NOT EXISTS idx_cb_org_sub
    ON customer_budgets (organization_id, subscription_id)
    WHERE subscription_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_cb_org_status_ts
    ON customer_budgets (organization_id, status, created_at DESC);

-- ============================================================================
-- 2. Authoritative PostgreSQL Live-Spend Estimates & Refresh State
-- ============================================================================

CREATE TABLE IF NOT EXISTS spend_estimates (
    id                              UUID            NOT NULL,
    organization_id                 UUID            NOT NULL,
    customer_id                     UUID            NOT NULL,
    subscription_id                 UUID            NOT NULL,
    subscription_period_id          UUID            NOT NULL,
    pricing_plan_id                 UUID            NOT NULL,
    pricing_plan_version_id         UUID            NOT NULL,
    plan_code                       VARCHAR(100)    NOT NULL,
    plan_name                       VARCHAR(200)    NOT NULL,
    version_number                  INTEGER         NOT NULL,
    currency                        VARCHAR(3)      NOT NULL,
    billing_period_start            TIMESTAMPTZ     NOT NULL,
    billing_period_end              TIMESTAMPTZ     NOT NULL,
    estimated_recurring_charges     NUMERIC(19,4)   NOT NULL DEFAULT 0,
    estimated_usage_charges         NUMERIC(19,4)   NOT NULL DEFAULT 0,
    estimated_package_charges       NUMERIC(19,4)   NOT NULL DEFAULT 0,
    estimated_commitment_impact     NUMERIC(19,4)   NOT NULL DEFAULT 0,
    estimated_proration_amount      NUMERIC(19,4)   NOT NULL DEFAULT 0,
    estimated_pre_tax_amount        NUMERIC(19,4)   NOT NULL DEFAULT 0,
    estimated_tax_amount            NUMERIC(19,4)   NOT NULL DEFAULT 0,
    estimated_total_before_credits  NUMERIC(19,4)   NOT NULL DEFAULT 0,
    eligible_credit_balance         NUMERIC(19,4)   NOT NULL DEFAULT 0,
    estimated_credit_offset         NUMERIC(19,4)   NOT NULL DEFAULT 0,
    estimated_amount_due            NUMERIC(19,4)   NOT NULL DEFAULT 0,
    tax_determined                  BOOLEAN         NOT NULL DEFAULT TRUE,
    tax_determination_note          VARCHAR(500),
    estimate_notice                 VARCHAR(500)    NOT NULL,
    metric_breakdown_json           JSONB           NOT NULL DEFAULT '[]'::jsonb,
    tax_breakdown_json              JSONB           NOT NULL DEFAULT '[]'::jsonb,
    needs_refresh                   BOOLEAN         NOT NULL DEFAULT FALSE,
    dirty_since                     TIMESTAMPTZ,
    last_calculated_at              TIMESTAMPTZ     NOT NULL,
    refresh_failure_count           INTEGER         NOT NULL DEFAULT 0,
    last_error                      VARCHAR(500),
    version                         BIGINT          NOT NULL DEFAULT 0,
    created_at                      TIMESTAMPTZ     NOT NULL,
    updated_at                      TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_spend_estimates PRIMARY KEY (id),
    CONSTRAINT uq_se_sub_period UNIQUE (subscription_id, subscription_period_id),
    CONSTRAINT chk_se_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_se_window CHECK (billing_period_end > billing_period_start)
);

CREATE INDEX IF NOT EXISTS idx_se_org_cust_ts
    ON spend_estimates (organization_id, customer_id, last_calculated_at DESC);

CREATE INDEX IF NOT EXISTS idx_se_due_refresh
    ON spend_estimates (needs_refresh, dirty_since ASC, last_calculated_at ASC);

-- ============================================================================
-- 3. Durable Threshold Alert Records & History (Exactly-Once Per Threshold/Period)
-- ============================================================================

CREATE TABLE IF NOT EXISTS budget_threshold_alerts (
    id                  UUID            NOT NULL,
    organization_id     UUID            NOT NULL,
    customer_id         UUID            NOT NULL,
    budget_id           UUID            NOT NULL,
    subscription_id     UUID,
    metric_id           UUID,
    billing_period_key  VARCHAR(80)     NOT NULL,
    period_start        TIMESTAMPTZ     NOT NULL,
    period_end          TIMESTAMPTZ     NOT NULL,
    threshold_percent   INTEGER         NOT NULL,
    consumed_amount     NUMERIC(19,4)   NOT NULL,
    budget_amount       NUMERIC(19,4)   NOT NULL,
    consumption_percent NUMERIC(9,4)    NOT NULL,
    currency            VARCHAR(3)      NOT NULL,
    delivery_status     VARCHAR(30)     NOT NULL DEFAULT 'PUBLISHED',
    outbox_event_id     UUID,
    triggered_at        TIMESTAMPTZ     NOT NULL,
    created_at          TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_budget_threshold_alerts PRIMARY KEY (id),
    CONSTRAINT fk_bta_budget FOREIGN KEY (budget_id) REFERENCES customer_budgets (id),
    CONSTRAINT uq_bta_dedup UNIQUE (budget_id, billing_period_key, threshold_percent),
    CONSTRAINT chk_bta_threshold_range CHECK (threshold_percent > 0 AND threshold_percent <= 1000),
    CONSTRAINT chk_bta_consumed_non_neg CHECK (consumed_amount >= 0),
    CONSTRAINT chk_bta_budget_pos CHECK (budget_amount > 0),
    CONSTRAINT chk_bta_pct_non_neg CHECK (consumption_percent >= 0),
    CONSTRAINT chk_bta_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_bta_status CHECK (delivery_status IN ('PENDING', 'PUBLISHED', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS idx_bta_org_cust_ts
    ON budget_threshold_alerts (organization_id, customer_id, triggered_at DESC);

CREATE INDEX IF NOT EXISTS idx_bta_budget_ts
    ON budget_threshold_alerts (budget_id, triggered_at DESC);

CREATE INDEX IF NOT EXISTS idx_bta_org_status_ts
    ON budget_threshold_alerts (organization_id, delivery_status, triggered_at DESC);

-- ============================================================================
-- 4. In-App Customer Notifications (com.meterflow.notification)
-- ============================================================================

CREATE TABLE IF NOT EXISTS notifications (
    id                  UUID            NOT NULL,
    organization_id     UUID            NOT NULL,
    customer_id         UUID,
    source_event_id     UUID            NOT NULL,
    event_type          VARCHAR(80)     NOT NULL,
    channel             VARCHAR(30)     NOT NULL DEFAULT 'IN_APP',
    title               VARCHAR(200)    NOT NULL,
    message             TEXT            NOT NULL,
    payload             JSONB           NOT NULL DEFAULT '{}'::jsonb,
    status              VARCHAR(20)     NOT NULL DEFAULT 'UNREAD',
    read_at             TIMESTAMPTZ,
    created_at          TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_notifications PRIMARY KEY (id),
    CONSTRAINT uq_notif_org_src_channel UNIQUE (organization_id, source_event_id, channel),
    CONSTRAINT chk_notif_channel CHECK (channel IN ('IN_APP')),
    CONSTRAINT chk_notif_status CHECK (status IN ('UNREAD', 'READ'))
);

CREATE INDEX IF NOT EXISTS idx_notif_org_status_ts
    ON notifications (organization_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_notif_org_cust_ts
    ON notifications (organization_id, customer_id, created_at DESC);
