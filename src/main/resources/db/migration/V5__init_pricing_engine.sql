-- Phase 5 Migration: Configurable Pricing Plans, Immutable Plan Versions,
-- Charge Components & Configurations, Tiers, Free Allowances, Minimum Commitments,
-- and Immutable Pricing Calculation & Traceability Tables.

CREATE TABLE IF NOT EXISTS pricing_plans (
    id              UUID            NOT NULL,
    organization_id UUID            NOT NULL,
    code            VARCHAR(80)     NOT NULL,
    name            VARCHAR(150)    NOT NULL,
    description     TEXT,
    currency        VARCHAR(3)      NOT NULL,
    status          VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE',
    version         BIGINT          NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ     NOT NULL,
    updated_at      TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_pricing_plans PRIMARY KEY (id),
    CONSTRAINT uq_pricing_plans_org_code UNIQUE (organization_id, code),
    CONSTRAINT chk_pricing_plans_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_pricing_plans_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

CREATE INDEX IF NOT EXISTS idx_pricing_plans_org_status
    ON pricing_plans (organization_id, status, currency);

CREATE TABLE IF NOT EXISTS pricing_plan_versions (
    id              UUID            NOT NULL,
    organization_id UUID            NOT NULL,
    pricing_plan_id UUID            NOT NULL,
    version_number  INTEGER         NOT NULL,
    status          VARCHAR(20)     NOT NULL DEFAULT 'DRAFT',
    billing_cycle   VARCHAR(20)     NOT NULL,
    currency        VARCHAR(3)      NOT NULL,
    effective_from  TIMESTAMPTZ,
    published_at    TIMESTAMPTZ,
    archived_at     TIMESTAMPTZ,
    version         BIGINT          NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ     NOT NULL,
    updated_at      TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_pricing_plan_versions PRIMARY KEY (id),
    CONSTRAINT fk_plan_ver_plan FOREIGN KEY (pricing_plan_id)
        REFERENCES pricing_plans (id),
    CONSTRAINT uq_plan_version_num UNIQUE (pricing_plan_id, version_number),
    CONSTRAINT chk_plan_ver_number CHECK (version_number >= 1),
    CONSTRAINT chk_plan_ver_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED')),
    CONSTRAINT chk_plan_ver_cycle CHECK (billing_cycle IN ('MONTHLY', 'ANNUAL')),
    CONSTRAINT chk_plan_ver_currency CHECK (currency IN ('BDT', 'USD'))
);

CREATE INDEX IF NOT EXISTS idx_plan_version_org_plan_status
    ON pricing_plan_versions (organization_id, pricing_plan_id, status);

CREATE TABLE IF NOT EXISTS pricing_components (
    id                      UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    pricing_plan_version_id UUID            NOT NULL,
    charge_type             VARCHAR(60)     NOT NULL,
    metric_id               UUID,
    metric_code             VARCHAR(100),
    display_name            VARCHAR(150)    NOT NULL,
    description             VARCHAR(500),
    sort_order              INTEGER         NOT NULL,
    proratable              BOOLEAN         NOT NULL DEFAULT FALSE,
    taxable                 BOOLEAN         NOT NULL DEFAULT TRUE,
    created_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_pricing_components PRIMARY KEY (id),
    CONSTRAINT fk_comp_plan_ver FOREIGN KEY (pricing_plan_version_id)
        REFERENCES pricing_plan_versions (id) ON DELETE CASCADE,
    CONSTRAINT uq_comp_ver_order UNIQUE (pricing_plan_version_id, sort_order),
    CONSTRAINT chk_comp_sort_order CHECK (sort_order >= 0)
);

CREATE INDEX IF NOT EXISTS idx_comp_ver
    ON pricing_components (pricing_plan_version_id);

CREATE TABLE IF NOT EXISTS charge_configurations (
    id                      UUID            NOT NULL,
    pricing_component_id    UUID            NOT NULL,
    currency                VARCHAR(3)      NOT NULL,
    flat_amount             NUMERIC(19,4),
    unit_price              NUMERIC(19,6),
    package_size            NUMERIC(24,6),
    package_price           NUMERIC(19,4),
    package_rounding_policy VARCHAR(30),
    seat_price              NUMERIC(19,4),
    integer_seats_only      BOOLEAN         NOT NULL DEFAULT TRUE,
    config_json             JSONB           NOT NULL DEFAULT '{}'::jsonb,
    CONSTRAINT pk_charge_configurations PRIMARY KEY (id),
    CONSTRAINT fk_charge_cfg_comp FOREIGN KEY (pricing_component_id)
        REFERENCES pricing_components (id) ON DELETE CASCADE,
    CONSTRAINT uq_charge_cfg_comp UNIQUE (pricing_component_id),
    CONSTRAINT chk_charge_cfg_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_charge_cfg_flat CHECK (flat_amount IS NULL OR flat_amount >= 0),
    CONSTRAINT chk_charge_cfg_unit CHECK (unit_price IS NULL OR unit_price >= 0),
    CONSTRAINT chk_charge_cfg_pkg_size CHECK (package_size IS NULL OR package_size > 0),
    CONSTRAINT chk_charge_cfg_pkg_price CHECK (package_price IS NULL OR package_price >= 0),
    CONSTRAINT chk_charge_cfg_pkg_policy CHECK (
        package_rounding_policy IS NULL OR package_rounding_policy IN ('CEILING', 'FLOOR', 'EXACT_PRORATION')
    ),
    CONSTRAINT chk_charge_cfg_seat CHECK (seat_price IS NULL OR seat_price >= 0)
);

CREATE TABLE IF NOT EXISTS tier_definitions (
    id                      UUID            NOT NULL,
    pricing_component_id    UUID            NOT NULL,
    tier_index              INTEGER         NOT NULL,
    lower_bound             NUMERIC(24,6)   NOT NULL,
    upper_bound             NUMERIC(24,6),
    unit_price              NUMERIC(19,6)   NOT NULL,
    flat_fee                NUMERIC(19,4)   NOT NULL DEFAULT 0,
    CONSTRAINT pk_tier_definitions PRIMARY KEY (id),
    CONSTRAINT fk_tier_def_comp FOREIGN KEY (pricing_component_id)
        REFERENCES pricing_components (id) ON DELETE CASCADE,
    CONSTRAINT uq_tier_def_comp_idx UNIQUE (pricing_component_id, tier_index),
    CONSTRAINT chk_tier_def_idx CHECK (tier_index >= 1),
    CONSTRAINT chk_tier_def_lower CHECK (lower_bound >= 0),
    CONSTRAINT chk_tier_def_bounds CHECK (upper_bound IS NULL OR upper_bound > lower_bound),
    CONSTRAINT chk_tier_def_unit CHECK (unit_price >= 0),
    CONSTRAINT chk_tier_def_flat CHECK (flat_fee >= 0)
);

CREATE INDEX IF NOT EXISTS idx_tier_def_comp
    ON tier_definitions (pricing_component_id, tier_index);

CREATE TABLE IF NOT EXISTS free_allowances (
    id                      UUID            NOT NULL,
    pricing_component_id    UUID            NOT NULL,
    allowance_quantity      NUMERIC(24,6)   NOT NULL,
    window_granularity      VARCHAR(20)     NOT NULL,
    rollover_allowed        BOOLEAN         NOT NULL DEFAULT FALSE,
    CONSTRAINT pk_free_allowances PRIMARY KEY (id),
    CONSTRAINT fk_free_allow_comp FOREIGN KEY (pricing_component_id)
        REFERENCES pricing_components (id) ON DELETE CASCADE,
    CONSTRAINT uq_free_allow_comp UNIQUE (pricing_component_id),
    CONSTRAINT chk_free_allow_qty CHECK (allowance_quantity >= 0),
    CONSTRAINT chk_free_allow_granularity CHECK (window_granularity IN ('HOURLY', 'DAILY', 'MONTHLY', 'CUSTOM'))
);

CREATE TABLE IF NOT EXISTS minimum_commitments (
    id                      UUID            NOT NULL,
    pricing_plan_version_id UUID            NOT NULL,
    pricing_component_id    UUID,
    scope                   VARCHAR(20)     NOT NULL,
    minimum_amount          NUMERIC(19,4)   NOT NULL,
    currency                VARCHAR(3)      NOT NULL,
    CONSTRAINT pk_minimum_commitments PRIMARY KEY (id),
    CONSTRAINT fk_min_commit_ver FOREIGN KEY (pricing_plan_version_id)
        REFERENCES pricing_plan_versions (id) ON DELETE CASCADE,
    CONSTRAINT fk_min_commit_comp FOREIGN KEY (pricing_component_id)
        REFERENCES pricing_components (id) ON DELETE CASCADE,
    CONSTRAINT chk_min_commit_scope CHECK (scope IN ('PLAN_LEVEL', 'COMPONENT_LEVEL')),
    CONSTRAINT chk_min_commit_amount CHECK (minimum_amount >= 0),
    CONSTRAINT chk_min_commit_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_min_commit_scope_target CHECK (
        (scope = 'PLAN_LEVEL' AND pricing_component_id IS NULL)
        OR (scope = 'COMPONENT_LEVEL' AND pricing_component_id IS NOT NULL)
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_min_commit_plan_level
    ON minimum_commitments (pricing_plan_version_id)
    WHERE scope = 'PLAN_LEVEL';

CREATE UNIQUE INDEX IF NOT EXISTS uq_min_commit_comp_level
    ON minimum_commitments (pricing_component_id)
    WHERE scope = 'COMPONENT_LEVEL';

CREATE INDEX IF NOT EXISTS idx_min_commit_ver
    ON minimum_commitments (pricing_plan_version_id);

CREATE TABLE IF NOT EXISTS pricing_calculations (
    id                              UUID            NOT NULL,
    organization_id                 UUID            NOT NULL,
    customer_id                     UUID            NOT NULL,
    pricing_plan_id                 UUID            NOT NULL,
    pricing_plan_version_id         UUID            NOT NULL,
    plan_code_snapshot              VARCHAR(80)     NOT NULL,
    plan_name_snapshot              VARCHAR(150)    NOT NULL,
    plan_version_number_snapshot    INTEGER         NOT NULL,
    currency                        VARCHAR(3)      NOT NULL,
    granularity                     VARCHAR(20)     NOT NULL,
    window_start                    TIMESTAMPTZ     NOT NULL,
    window_end                      TIMESTAMPTZ     NOT NULL,
    subtotal_before_commitment      NUMERIC(19,4)   NOT NULL,
    minimum_commitment_amount       NUMERIC(19,4),
    commitment_top_up_amount        NUMERIC(19,4)   NOT NULL DEFAULT 0,
    pre_rounding_total              NUMERIC(24,10)  NOT NULL,
    final_total_amount              NUMERIC(19,4)   NOT NULL,
    rounding_mode                   VARCHAR(20)     NOT NULL,
    trace_summary                   JSONB           NOT NULL DEFAULT '{}'::jsonb,
    calculated_by_user_id           UUID,
    calculated_at                   TIMESTAMPTZ     NOT NULL,
    version                         BIGINT          NOT NULL DEFAULT 0,
    CONSTRAINT pk_pricing_calculations PRIMARY KEY (id),
    CONSTRAINT fk_calc_plan_ver FOREIGN KEY (pricing_plan_version_id)
        REFERENCES pricing_plan_versions (id),
    CONSTRAINT chk_calc_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_calc_granularity CHECK (granularity IN ('HOURLY', 'DAILY', 'MONTHLY', 'CUSTOM')),
    CONSTRAINT chk_calc_window CHECK (window_end > window_start),
    CONSTRAINT chk_calc_amounts CHECK (
        subtotal_before_commitment >= 0
        AND commitment_top_up_amount >= 0
        AND final_total_amount >= 0
    )
);

CREATE INDEX IF NOT EXISTS idx_pricing_calc_org_cust
    ON pricing_calculations (organization_id, customer_id, calculated_at DESC);

CREATE INDEX IF NOT EXISTS idx_pricing_calc_org_ver
    ON pricing_calculations (organization_id, pricing_plan_version_id, calculated_at DESC);

CREATE TABLE IF NOT EXISTS pricing_calculation_lines (
    id                          UUID            NOT NULL,
    pricing_calculation_id      UUID            NOT NULL,
    pricing_component_id        UUID            NOT NULL,
    sort_order                  INTEGER         NOT NULL,
    component_name_snapshot     VARCHAR(150)    NOT NULL,
    charge_type                 VARCHAR(60)     NOT NULL,
    metric_id                   UUID,
    metric_code                 VARCHAR(100),
    aggregation_id              UUID,
    aggregation_revision        BIGINT,
    original_quantity           NUMERIC(24,6)   NOT NULL,
    free_allowance_quantity     NUMERIC(24,6)   NOT NULL DEFAULT 0,
    consumed_allowance_quantity NUMERIC(24,6)   NOT NULL DEFAULT 0,
    billable_quantity           NUMERIC(24,6)   NOT NULL,
    unit_price                  NUMERIC(19,6),
    package_size                NUMERIC(24,6),
    package_rounding_policy     VARCHAR(30),
    packages_charged            NUMERIC(24,6),
    minimum_commitment_amount   NUMERIC(19,4),
    commitment_top_up_amount    NUMERIC(19,4)   NOT NULL DEFAULT 0,
    pre_rounding_amount         NUMERIC(24,10)  NOT NULL,
    final_amount                NUMERIC(19,4)   NOT NULL,
    currency                    VARCHAR(3)      NOT NULL,
    rounding_mode               VARCHAR(20)     NOT NULL,
    trace_payload               JSONB           NOT NULL DEFAULT '{}'::jsonb,
    CONSTRAINT pk_pricing_calc_lines PRIMARY KEY (id),
    CONSTRAINT fk_calc_line_parent FOREIGN KEY (pricing_calculation_id)
        REFERENCES pricing_calculations (id) ON DELETE CASCADE,
    CONSTRAINT uq_calc_line_order UNIQUE (pricing_calculation_id, sort_order),
    CONSTRAINT chk_calc_line_quantities CHECK (
        original_quantity >= 0
        AND free_allowance_quantity >= 0
        AND consumed_allowance_quantity >= 0
        AND billable_quantity >= 0
        AND commitment_top_up_amount >= 0
        AND final_amount >= 0
    )
);

CREATE INDEX IF NOT EXISTS idx_calc_line_agg
    ON pricing_calculation_lines (aggregation_id);

CREATE TABLE IF NOT EXISTS pricing_calculation_tier_allocations (
    id                          UUID            NOT NULL,
    pricing_calculation_line_id UUID            NOT NULL,
    tier_index                  INTEGER         NOT NULL,
    lower_bound                 NUMERIC(24,6)   NOT NULL,
    upper_bound                 NUMERIC(24,6),
    unit_price                  NUMERIC(19,6)   NOT NULL,
    flat_fee                    NUMERIC(19,4)   NOT NULL DEFAULT 0,
    allocated_quantity          NUMERIC(24,6)   NOT NULL,
    tier_amount                 NUMERIC(24,10)  NOT NULL,
    selected                    BOOLEAN         NOT NULL DEFAULT FALSE,
    CONSTRAINT pk_pricing_calc_tier_alloc PRIMARY KEY (id),
    CONSTRAINT fk_calc_tier_line FOREIGN KEY (pricing_calculation_line_id)
        REFERENCES pricing_calculation_lines (id) ON DELETE CASCADE,
    CONSTRAINT uq_calc_tier_order UNIQUE (pricing_calculation_line_id, tier_index)
);
