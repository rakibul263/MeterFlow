-- Phase 6 Migration: Command Idempotency Registry, Trial Configurations,
-- Subscriptions, Billing Periods, Scheduled/Immediate Changes,
-- Proration Adjustments, and Immutable Subscription History.

CREATE TABLE IF NOT EXISTS idempotency_records (
    id                  UUID            NOT NULL,
    scope_type          VARCHAR(50)     NOT NULL,
    scope_id            UUID            NOT NULL,
    idempotency_key     VARCHAR(128)    NOT NULL,
    request_hash        VARCHAR(64)     NOT NULL,
    response_status     INTEGER         NOT NULL,
    response_snapshot   JSONB           NOT NULL,
    created_at          TIMESTAMPTZ     NOT NULL,
    expires_at          TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_idempotency_records PRIMARY KEY (id),
    CONSTRAINT uq_idempotency_scope_key UNIQUE (scope_type, scope_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_idempotency_expires_at
    ON idempotency_records (expires_at);

CREATE TABLE IF NOT EXISTS trial_configurations (
    id                          UUID            NOT NULL,
    organization_id             UUID            NOT NULL,
    pricing_plan_version_id     UUID            NOT NULL,
    trial_days                  INTEGER         NOT NULL,
    auto_convert_to_paid        BOOLEAN         NOT NULL DEFAULT TRUE,
    usage_included_during_trial BOOLEAN         NOT NULL DEFAULT TRUE,
    created_at                  TIMESTAMPTZ     NOT NULL,
    updated_at                  TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_trial_configurations PRIMARY KEY (id),
    CONSTRAINT uq_trial_cfg_org_ver UNIQUE (organization_id, pricing_plan_version_id),
    CONSTRAINT chk_trial_days CHECK (trial_days > 0)
);

CREATE TABLE IF NOT EXISTS subscriptions (
    id                          UUID            NOT NULL,
    organization_id             UUID            NOT NULL,
    customer_id                 UUID            NOT NULL,
    pricing_plan_id             UUID            NOT NULL,
    pricing_plan_version_id     UUID            NOT NULL,
    currency                    VARCHAR(3)      NOT NULL,
    billing_cycle               VARCHAR(20)     NOT NULL,
    status                      VARCHAR(20)     NOT NULL,
    seat_count                  INTEGER         NOT NULL DEFAULT 1,
    usage_eligible              BOOLEAN         NOT NULL DEFAULT TRUE,
    anchor_day                  INTEGER         NOT NULL,
    anchor_timestamp            TIMESTAMPTZ     NOT NULL,
    started_at                  TIMESTAMPTZ     NOT NULL,
    current_period_start        TIMESTAMPTZ,
    current_period_end          TIMESTAMPTZ,
    next_renewal_at             TIMESTAMPTZ,
    trial_start                 TIMESTAMPTZ,
    trial_end                   TIMESTAMPTZ,
    trial_auto_convert          BOOLEAN         NOT NULL DEFAULT FALSE,
    trial_usage_included        BOOLEAN         NOT NULL DEFAULT TRUE,
    cancel_at_period_end        BOOLEAN         NOT NULL DEFAULT FALSE,
    cancellation_requested_at   TIMESTAMPTZ,
    cancellation_effective_at   TIMESTAMPTZ,
    cancelled_at                TIMESTAMPTZ,
    cancellation_reason         VARCHAR(500),
    paused_at                   TIMESTAMPTZ,
    resumed_at                  TIMESTAMPTZ,
    pause_reason                VARCHAR(500),
    version                     BIGINT          NOT NULL DEFAULT 0,
    created_at                  TIMESTAMPTZ     NOT NULL,
    updated_at                  TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_subscriptions PRIMARY KEY (id),
    CONSTRAINT fk_sub_plan_ver FOREIGN KEY (pricing_plan_version_id)
        REFERENCES pricing_plan_versions (id),
    CONSTRAINT chk_sub_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_sub_cycle CHECK (billing_cycle IN ('MONTHLY', 'ANNUAL')),
    CONSTRAINT chk_sub_status CHECK (
        status IN ('PENDING', 'TRIALING', 'ACTIVE', 'PAUSED', 'PAST_DUE', 'SUSPENDED', 'CANCELLED', 'EXPIRED')
    ),
    CONSTRAINT chk_sub_seats CHECK (seat_count >= 1),
    CONSTRAINT chk_sub_anchor_day CHECK (anchor_day BETWEEN 1 AND 31)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_sub_active_org_cust_plan
    ON subscriptions (organization_id, customer_id, pricing_plan_id)
    WHERE status IN ('PENDING', 'TRIALING', 'ACTIVE', 'PAUSED', 'PAST_DUE', 'SUSPENDED');

CREATE INDEX IF NOT EXISTS idx_sub_org_status
    ON subscriptions (organization_id, status, current_period_end);

CREATE INDEX IF NOT EXISTS idx_sub_org_customer
    ON subscriptions (organization_id, customer_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_sub_due_trials
    ON subscriptions (trial_end, id)
    WHERE status = 'TRIALING';

CREATE INDEX IF NOT EXISTS idx_sub_due_renewals
    ON subscriptions (current_period_end, id)
    WHERE status = 'ACTIVE';

CREATE TABLE IF NOT EXISTS subscription_periods (
    id                      UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    subscription_id         UUID            NOT NULL,
    pricing_plan_version_id UUID            NOT NULL,
    period_index            INTEGER         NOT NULL,
    period_start            TIMESTAMPTZ     NOT NULL,
    period_end              TIMESTAMPTZ     NOT NULL,
    grace_ends_at           TIMESTAMPTZ     NOT NULL,
    is_trial                BOOLEAN         NOT NULL DEFAULT FALSE,
    status                  VARCHAR(25)     NOT NULL,
    closed_at               TIMESTAMPTZ,
    version                 BIGINT          NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_subscription_periods PRIMARY KEY (id),
    CONSTRAINT fk_sub_periods_sub FOREIGN KEY (subscription_id)
        REFERENCES subscriptions (id) ON DELETE CASCADE,
    CONSTRAINT uq_sub_period_idx UNIQUE (subscription_id, period_index),
    CONSTRAINT uq_sub_period_window UNIQUE (subscription_id, period_start, period_end),
    CONSTRAINT chk_sub_period_window CHECK (period_end > period_start),
    CONSTRAINT chk_sub_period_status CHECK (status IN ('OPEN', 'CLOSED_IN_GRACE', 'FINALIZED_CLOSED'))
);

CREATE INDEX IF NOT EXISTS idx_sub_periods_boundary
    ON subscription_periods (organization_id, subscription_id, status, period_end);

CREATE TABLE IF NOT EXISTS subscription_changes (
    id                  UUID            NOT NULL,
    organization_id     UUID            NOT NULL,
    subscription_id     UUID            NOT NULL,
    change_type         VARCHAR(30)     NOT NULL,
    timing              VARCHAR(20)     NOT NULL,
    status              VARCHAR(20)     NOT NULL,
    from_plan_id        UUID            NOT NULL,
    from_plan_version_id UUID           NOT NULL,
    to_plan_id          UUID            NOT NULL,
    to_plan_version_id  UUID            NOT NULL,
    from_seat_count     INTEGER         NOT NULL,
    to_seat_count       INTEGER         NOT NULL,
    effective_at        TIMESTAMPTZ     NOT NULL,
    applied_at          TIMESTAMPTZ,
    reason              VARCHAR(500),
    requested_by        VARCHAR(120),
    idempotency_key     VARCHAR(128),
    version             BIGINT          NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ     NOT NULL,
    updated_at          TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_subscription_changes PRIMARY KEY (id),
    CONSTRAINT fk_sub_changes_sub FOREIGN KEY (subscription_id)
        REFERENCES subscriptions (id) ON DELETE CASCADE,
    CONSTRAINT chk_sub_change_type CHECK (
        change_type IN ('PLAN_UPGRADE', 'PLAN_DOWNGRADE', 'SEAT_CHANGE', 'MIGRATION')
    ),
    CONSTRAINT chk_sub_change_timing CHECK (timing IN ('IMMEDIATE', 'END_OF_PERIOD')),
    CONSTRAINT chk_sub_change_status CHECK (status IN ('PENDING', 'APPLIED', 'CANCELLED', 'SUPERSEDED')),
    CONSTRAINT chk_sub_change_seats CHECK (from_seat_count >= 1 AND to_seat_count >= 1)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_sub_change_idem
    ON subscription_changes (subscription_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_sub_changes_sub_created
    ON subscription_changes (subscription_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_sub_changes_pending
    ON subscription_changes (status, effective_at, id)
    WHERE status = 'PENDING';

CREATE TABLE IF NOT EXISTS proration_adjustments (
    id                          UUID            NOT NULL,
    organization_id             UUID            NOT NULL,
    subscription_id             UUID            NOT NULL,
    subscription_change_id      UUID            NOT NULL,
    old_plan_version_id         UUID            NOT NULL,
    new_plan_version_id         UUID            NOT NULL,
    currency                    VARCHAR(3)      NOT NULL,
    old_recurring_amount        NUMERIC(19,4)   NOT NULL,
    new_recurring_amount        NUMERIC(19,4)   NOT NULL,
    period_start                TIMESTAMPTZ     NOT NULL,
    period_end                  TIMESTAMPTZ     NOT NULL,
    effective_at                TIMESTAMPTZ     NOT NULL,
    remaining_duration_seconds  BIGINT          NOT NULL,
    total_duration_seconds      BIGINT          NOT NULL,
    proration_fraction          NUMERIC(24,12)  NOT NULL,
    unused_old_value            NUMERIC(19,4)   NOT NULL,
    remaining_new_value         NUMERIC(19,4)   NOT NULL,
    net_adjustment_amount       NUMERIC(19,4)   NOT NULL,
    rounding_mode               VARCHAR(20)     NOT NULL,
    trace_payload               JSONB           NOT NULL DEFAULT '{}'::jsonb,
    calculated_at               TIMESTAMPTZ     NOT NULL,
    created_at                  TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_proration_adjustments PRIMARY KEY (id),
    CONSTRAINT fk_proration_sub FOREIGN KEY (subscription_id)
        REFERENCES subscriptions (id) ON DELETE CASCADE,
    CONSTRAINT fk_proration_change FOREIGN KEY (subscription_change_id)
        REFERENCES subscription_changes (id) ON DELETE CASCADE,
    CONSTRAINT uq_proration_change UNIQUE (subscription_change_id),
    CONSTRAINT chk_proration_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_proration_durations CHECK (
        total_duration_seconds > 0 AND remaining_duration_seconds >= 0
    )
);

CREATE INDEX IF NOT EXISTS idx_proration_org_sub
    ON proration_adjustments (organization_id, subscription_id, calculated_at DESC);

CREATE TABLE IF NOT EXISTS subscription_history (
    id                      UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    subscription_id         UUID            NOT NULL,
    event_type              VARCHAR(50)     NOT NULL,
    from_status             VARCHAR(20),
    to_status               VARCHAR(20)     NOT NULL,
    from_plan_version_id    UUID,
    to_plan_version_id      UUID,
    effective_at            TIMESTAMPTZ     NOT NULL,
    actor_user_id           UUID,
    actor_identity          VARCHAR(120)    NOT NULL,
    reason                  VARCHAR(500),
    metadata                JSONB           NOT NULL DEFAULT '{}'::jsonb,
    created_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_subscription_history PRIMARY KEY (id),
    CONSTRAINT fk_sub_history_sub FOREIGN KEY (subscription_id)
        REFERENCES subscriptions (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_sub_history_sub_ts
    ON subscription_history (subscription_id, created_at DESC);
