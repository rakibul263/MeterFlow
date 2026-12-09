-- Phase 10 Migration: Payments, Payment Attempts, Dunning Lifecycle, Retry Queue,
-- Customer Payment Standing, Invoice Settlement Projections, and Audit History

-- ============================================================================
-- 1. Customer Account Payment Standing (com.meterflow.payments)
-- ============================================================================

CREATE TABLE IF NOT EXISTS customer_payment_accounts (
    id                          UUID            NOT NULL,
    organization_id             UUID            NOT NULL,
    customer_id                 UUID            NOT NULL,
    payment_status              VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE',
    active_dunning_count        INTEGER         NOT NULL DEFAULT 0,
    manual_suspension_hold      BOOLEAN         NOT NULL DEFAULT FALSE,
    suspension_reason           VARCHAR(500),
    past_due_since              TIMESTAMPTZ,
    suspended_at                TIMESTAMPTZ,
    reactivated_at              TIMESTAMPTZ,
    last_payment_failure_at     TIMESTAMPTZ,
    last_payment_succeeded_at   TIMESTAMPTZ,
    version                     BIGINT          NOT NULL DEFAULT 0,
    created_at                  TIMESTAMPTZ     NOT NULL,
    updated_at                  TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_customer_payment_accounts PRIMARY KEY (id),
    CONSTRAINT uq_cpa_org_cust UNIQUE (organization_id, customer_id),
    CONSTRAINT chk_cpa_status CHECK (payment_status IN ('ACTIVE', 'PAST_DUE', 'SUSPENDED')),
    CONSTRAINT chk_cpa_dunning_non_neg CHECK (active_dunning_count >= 0)
);

CREATE INDEX IF NOT EXISTS idx_cpa_org_status
    ON customer_payment_accounts (organization_id, payment_status, updated_at DESC);

CREATE TABLE IF NOT EXISTS customer_payment_status_history (
    id                          UUID            NOT NULL,
    organization_id             UUID            NOT NULL,
    customer_id                 UUID            NOT NULL,
    customer_payment_account_id UUID            NOT NULL,
    from_status                 VARCHAR(20),
    to_status                   VARCHAR(20)     NOT NULL,
    trigger_type                VARCHAR(40)     NOT NULL,
    payment_id                  UUID,
    dunning_record_id           UUID,
    reason                      VARCHAR(500),
    actor_user_id               UUID,
    actor_identity              VARCHAR(120)    NOT NULL,
    created_at                  TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_customer_payment_status_history PRIMARY KEY (id),
    CONSTRAINT fk_cpsh_account FOREIGN KEY (customer_payment_account_id)
        REFERENCES customer_payment_accounts (id) ON DELETE CASCADE,
    CONSTRAINT chk_cpsh_to_status CHECK (to_status IN ('ACTIVE', 'PAST_DUE', 'SUSPENDED'))
);

CREATE INDEX IF NOT EXISTS idx_cpsh_org_cust_ts
    ON customer_payment_status_history (organization_id, customer_id, created_at DESC);

-- ============================================================================
-- 2. Invoice Operational Payment Status Projection (Preserves Finalized Invoices)
-- ============================================================================

CREATE TABLE IF NOT EXISTS invoice_payment_statuses (
    invoice_id                  UUID            NOT NULL,
    organization_id             UUID            NOT NULL,
    customer_id                 UUID            NOT NULL,
    subscription_id             UUID,
    currency                    VARCHAR(3)      NOT NULL,
    invoice_grand_total         NUMERIC(19,4)   NOT NULL,
    net_payable_after_credits   NUMERIC(19,4)   NOT NULL,
    settled_paid_amount         NUMERIC(19,4)   NOT NULL DEFAULT 0,
    outstanding_amount          NUMERIC(19,4)   NOT NULL,
    payment_status              VARCHAR(25)     NOT NULL,
    last_payment_id             UUID,
    last_payment_status         VARCHAR(25),
    due_date                    TIMESTAMPTZ     NOT NULL,
    paid_at                     TIMESTAMPTZ,
    version                     BIGINT          NOT NULL DEFAULT 0,
    created_at                  TIMESTAMPTZ     NOT NULL,
    updated_at                  TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_invoice_payment_statuses PRIMARY KEY (invoice_id),
    CONSTRAINT fk_ips_invoice FOREIGN KEY (invoice_id)
        REFERENCES invoices (id),
    CONSTRAINT chk_ips_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_ips_amounts CHECK (
        invoice_grand_total >= 0
        AND net_payable_after_credits >= 0
        AND net_payable_after_credits <= invoice_grand_total
        AND settled_paid_amount >= 0
        AND outstanding_amount >= 0
    ),
    CONSTRAINT chk_ips_status CHECK (
        payment_status IN ('NOT_REQUIRED', 'UNPAID', 'PARTIALLY_PAID', 'PAID', 'PAST_DUE', 'SUSPENDED', 'SETTLED_BY_CREDITS')
    )
);

CREATE INDEX IF NOT EXISTS idx_ips_org_cust_status
    ON invoice_payment_statuses (organization_id, customer_id, payment_status, due_date);

CREATE INDEX IF NOT EXISTS idx_ips_org_status_upd
    ON invoice_payment_statuses (organization_id, payment_status, updated_at DESC);

-- ============================================================================
-- 3. Payments & Append-Only Provider Attempts
-- ============================================================================

CREATE TABLE IF NOT EXISTS payments (
    id                          UUID            NOT NULL,
    organization_id             UUID            NOT NULL,
    customer_id                 UUID            NOT NULL,
    invoice_id                  UUID            NOT NULL,
    subscription_id             UUID,
    currency                    VARCHAR(3)      NOT NULL,
    amount                      NUMERIC(19,4)   NOT NULL,
    status                      VARCHAR(25)     NOT NULL,
    provider_name               VARCHAR(40)     NOT NULL DEFAULT 'MOCK_PROVIDER',
    provider_payment_ref        VARCHAR(120),
    payment_method_token_masked VARCHAR(64),
    initiation_source           VARCHAR(30)     NOT NULL,
    idempotency_key             VARCHAR(128),
    attempt_count               INTEGER         NOT NULL DEFAULT 0,
    failure_code                VARCHAR(80),
    failure_reason              VARCHAR(500),
    initiated_at                TIMESTAMPTZ     NOT NULL,
    completed_at                TIMESTAMPTZ,
    version                     BIGINT          NOT NULL DEFAULT 0,
    created_at                  TIMESTAMPTZ     NOT NULL,
    updated_at                  TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_payments PRIMARY KEY (id),
    CONSTRAINT fk_pay_invoice FOREIGN KEY (invoice_id)
        REFERENCES invoices (id),
    CONSTRAINT chk_pay_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_pay_amount_pos CHECK (amount > 0),
    CONSTRAINT chk_pay_status CHECK (
        status IN ('PENDING', 'PROCESSING', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'REQUIRES_REVIEW')
    ),
    CONSTRAINT chk_pay_source CHECK (
        initiation_source IN ('AUTO_FINALIZATION', 'MANUAL_PORTAL', 'DUNNING_RETRY')
    ),
    CONSTRAINT chk_pay_attempt_non_neg CHECK (attempt_count >= 0)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_payments_org_idempotency
    ON payments (organization_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_payments_one_inflight_invoice
    ON payments (invoice_id)
    WHERE status IN ('PENDING', 'PROCESSING', 'REQUIRES_REVIEW');

CREATE INDEX IF NOT EXISTS idx_payments_org_inv_created
    ON payments (organization_id, invoice_id, created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_payments_org_cust_status
    ON payments (organization_id, customer_id, status, created_at DESC, id DESC);

CREATE TABLE IF NOT EXISTS payment_attempts (
    id                      UUID            NOT NULL,
    payment_id              UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    invoice_id              UUID            NOT NULL,
    attempt_number          INTEGER         NOT NULL,
    trigger_source          VARCHAR(35)     NOT NULL,
    dunning_retry_id        UUID,
    provider_name           VARCHAR(40)     NOT NULL,
    provider_idempotency_key VARCHAR(128)   NOT NULL,
    provider_reference      VARCHAR(120),
    status                  VARCHAR(25)     NOT NULL,
    failure_code            VARCHAR(80),
    failure_description     VARCHAR(500),
    provider_metadata       JSONB           NOT NULL DEFAULT '{}'::jsonb,
    duration_ms             INTEGER,
    initiated_at            TIMESTAMPTZ     NOT NULL,
    completed_at            TIMESTAMPTZ,
    CONSTRAINT pk_payment_attempts PRIMARY KEY (id),
    CONSTRAINT fk_pa_payment FOREIGN KEY (payment_id)
        REFERENCES payments (id) ON DELETE CASCADE,
    CONSTRAINT uq_pay_attempt_num UNIQUE (payment_id, attempt_number),
    CONSTRAINT chk_pa_num_pos CHECK (attempt_number >= 1),
    CONSTRAINT chk_pa_trigger CHECK (
        trigger_source IN ('INITIAL', 'MANUAL', 'DUNNING_DAY_1', 'DUNNING_DAY_3', 'DUNNING_DAY_7', 'MANUAL_REVIEW_RESOLUTION')
    ),
    CONSTRAINT chk_pa_status CHECK (
        status IN ('INITIATED', 'SUCCEEDED', 'FAILED', 'REQUIRES_REVIEW')
    ),
    CONSTRAINT chk_pa_duration_non_neg CHECK (duration_ms IS NULL OR duration_ms >= 0)
);

CREATE INDEX IF NOT EXISTS idx_pay_attempt_payment
    ON payment_attempts (payment_id, attempt_number ASC);

CREATE INDEX IF NOT EXISTS idx_pay_attempt_org_inv
    ON payment_attempts (organization_id, invoice_id, initiated_at DESC);

-- ============================================================================
-- 4. Dunning Lifecycle, Day 1/3/7 Retries, and Immutable History
-- ============================================================================

CREATE TABLE IF NOT EXISTS dunning_records (
    id                      UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    customer_id             UUID            NOT NULL,
    invoice_id              UUID            NOT NULL,
    subscription_id         UUID,
    payment_id              UUID            NOT NULL,
    currency                VARCHAR(3)      NOT NULL,
    original_due_amount     NUMERIC(19,4)   NOT NULL,
    state                   VARCHAR(25)     NOT NULL,
    current_step            INTEGER         NOT NULL DEFAULT 0,
    initial_failed_at       TIMESTAMPTZ     NOT NULL,
    next_retry_at           TIMESTAMPTZ,
    suspended_at            TIMESTAMPTZ,
    resolved_at             TIMESTAMPTZ,
    resolution_reason       VARCHAR(500),
    last_failure_code       VARCHAR(80),
    last_failure_reason     VARCHAR(500),
    version                 BIGINT          NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ     NOT NULL,
    updated_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_dunning_records PRIMARY KEY (id),
    CONSTRAINT fk_dr_invoice FOREIGN KEY (invoice_id)
        REFERENCES invoices (id),
    CONSTRAINT fk_dr_payment FOREIGN KEY (payment_id)
        REFERENCES payments (id),
    CONSTRAINT chk_dr_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_dr_due_pos CHECK (original_due_amount > 0),
    CONSTRAINT chk_dr_state CHECK (
        state IN ('PAST_DUE', 'RETRYING', 'SUSPENDED', 'RECOVERED', 'WRITTEN_OFF')
    ),
    CONSTRAINT chk_dr_step_non_neg CHECK (current_step >= 0)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_dunning_active_invoice
    ON dunning_records (invoice_id)
    WHERE state IN ('PAST_DUE', 'RETRYING', 'SUSPENDED');

CREATE INDEX IF NOT EXISTS idx_dunning_org_cust_state
    ON dunning_records (organization_id, customer_id, state, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_dunning_org_state
    ON dunning_records (organization_id, state, next_retry_at);

CREATE TABLE IF NOT EXISTS payment_retries (
    id                      UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    dunning_record_id       UUID            NOT NULL,
    payment_id              UUID            NOT NULL,
    invoice_id              UUID            NOT NULL,
    retry_day_offset        INTEGER         NOT NULL,
    scheduled_at            TIMESTAMPTZ     NOT NULL,
    status                  VARCHAR(25)     NOT NULL,
    claimed_at              TIMESTAMPTZ,
    executed_at             TIMESTAMPTZ,
    attempt_id              UUID,
    failure_code            VARCHAR(80),
    failure_reason          VARCHAR(500),
    version                 BIGINT          NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ     NOT NULL,
    updated_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_payment_retries PRIMARY KEY (id),
    CONSTRAINT fk_pr_dunning FOREIGN KEY (dunning_record_id)
        REFERENCES dunning_records (id) ON DELETE CASCADE,
    CONSTRAINT fk_pr_payment FOREIGN KEY (payment_id)
        REFERENCES payments (id),
    CONSTRAINT fk_pr_attempt FOREIGN KEY (attempt_id)
        REFERENCES payment_attempts (id),
    CONSTRAINT uq_retry_dunning_day UNIQUE (dunning_record_id, retry_day_offset),
    CONSTRAINT chk_pr_day_pos CHECK (retry_day_offset >= 1),
    CONSTRAINT chk_pr_status CHECK (
        status IN ('SCHEDULED', 'CLAIMED', 'EXECUTED', 'CANCELLED', 'SKIPPED')
    )
);

CREATE INDEX IF NOT EXISTS idx_payment_retries_due
    ON payment_retries (scheduled_at ASC, id ASC)
    WHERE status = 'SCHEDULED';

CREATE INDEX IF NOT EXISTS idx_payment_retries_dunning
    ON payment_retries (dunning_record_id, retry_day_offset ASC);

CREATE TABLE IF NOT EXISTS dunning_history (
    id                      UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    dunning_record_id       UUID            NOT NULL,
    event_type              VARCHAR(50)     NOT NULL,
    from_state              VARCHAR(25),
    to_state                VARCHAR(25)     NOT NULL,
    retry_day_offset        INTEGER,
    payment_id              UUID,
    attempt_id              UUID,
    actor_user_id           UUID,
    actor_identity          VARCHAR(120)    NOT NULL,
    reason                  VARCHAR(500),
    metadata                JSONB           NOT NULL DEFAULT '{}'::jsonb,
    created_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_dunning_history PRIMARY KEY (id),
    CONSTRAINT fk_dh_dunning FOREIGN KEY (dunning_record_id)
        REFERENCES dunning_records (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_dunning_history_rec_ts
    ON dunning_history (dunning_record_id, created_at DESC);
