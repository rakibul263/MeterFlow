-- Phase 7 Migration: Spring Batch 6 Metadata, Configurable Tax/VAT Rules,
-- Concurrency-Safe Invoice Sequences, Billing Runs, Invoices, Invoice Lines,
-- Tax Snapshots, Proration Consumption Guards, and Finalized Immutability.

-- ============================================================================
-- 1. Spring Batch 6 PostgreSQL Metadata Tables & Sequences
-- ============================================================================

CREATE TABLE IF NOT EXISTS BATCH_JOB_INSTANCE (
    JOB_INSTANCE_ID BIGINT          NOT NULL PRIMARY KEY,
    VERSION         BIGINT,
    JOB_NAME        VARCHAR(100)    NOT NULL,
    JOB_KEY         VARCHAR(32)     NOT NULL,
    CONSTRAINT JOB_INST_UN UNIQUE (JOB_NAME, JOB_KEY)
);

CREATE TABLE IF NOT EXISTS BATCH_JOB_EXECUTION (
    JOB_EXECUTION_ID    BIGINT          NOT NULL PRIMARY KEY,
    VERSION             BIGINT,
    JOB_INSTANCE_ID     BIGINT          NOT NULL,
    CREATE_TIME         TIMESTAMP       NOT NULL,
    START_TIME          TIMESTAMP       DEFAULT NULL,
    END_TIME            TIMESTAMP       DEFAULT NULL,
    STATUS              VARCHAR(10),
    EXIT_CODE           VARCHAR(2500),
    EXIT_MESSAGE        VARCHAR(2500),
    LAST_UPDATED        TIMESTAMP,
    CONSTRAINT JOB_INST_EXEC_FK FOREIGN KEY (JOB_INSTANCE_ID)
        REFERENCES BATCH_JOB_INSTANCE (JOB_INSTANCE_ID)
);

CREATE TABLE IF NOT EXISTS BATCH_JOB_EXECUTION_PARAMS (
    JOB_EXECUTION_ID    BIGINT          NOT NULL,
    PARAMETER_NAME      VARCHAR(100)    NOT NULL,
    PARAMETER_TYPE      VARCHAR(100)    NOT NULL,
    PARAMETER_VALUE     VARCHAR(2500),
    IDENTIFYING         CHAR(1)         NOT NULL,
    CONSTRAINT JOB_EXEC_PARAMS_FK FOREIGN KEY (JOB_EXECUTION_ID)
        REFERENCES BATCH_JOB_EXECUTION (JOB_EXECUTION_ID)
);

CREATE TABLE IF NOT EXISTS BATCH_STEP_EXECUTION (
    STEP_EXECUTION_ID   BIGINT          NOT NULL PRIMARY KEY,
    VERSION             BIGINT          NOT NULL,
    STEP_NAME           VARCHAR(100)    NOT NULL,
    JOB_EXECUTION_ID    BIGINT          NOT NULL,
    CREATE_TIME         TIMESTAMP       NOT NULL,
    START_TIME          TIMESTAMP       DEFAULT NULL,
    END_TIME            TIMESTAMP       DEFAULT NULL,
    STATUS              VARCHAR(10),
    COMMIT_COUNT        BIGINT,
    READ_COUNT          BIGINT,
    FILTER_COUNT        BIGINT,
    WRITE_COUNT         BIGINT,
    READ_SKIP_COUNT     BIGINT,
    WRITE_SKIP_COUNT    BIGINT,
    PROCESS_SKIP_COUNT  BIGINT,
    ROLLBACK_COUNT      BIGINT,
    EXIT_CODE           VARCHAR(2500),
    EXIT_MESSAGE        VARCHAR(2500),
    LAST_UPDATED        TIMESTAMP,
    CONSTRAINT JOB_EXEC_STEP_FK FOREIGN KEY (JOB_EXECUTION_ID)
        REFERENCES BATCH_JOB_EXECUTION (JOB_EXECUTION_ID)
);

CREATE TABLE IF NOT EXISTS BATCH_STEP_EXECUTION_CONTEXT (
    STEP_EXECUTION_ID   BIGINT          NOT NULL PRIMARY KEY,
    SHORT_CONTEXT       VARCHAR(2500)   NOT NULL,
    SERIALIZED_CONTEXT  TEXT,
    CONSTRAINT STEP_EXEC_CTX_FK FOREIGN KEY (STEP_EXECUTION_ID)
        REFERENCES BATCH_STEP_EXECUTION (STEP_EXECUTION_ID)
);

CREATE TABLE IF NOT EXISTS BATCH_JOB_EXECUTION_CONTEXT (
    JOB_EXECUTION_ID    BIGINT          NOT NULL PRIMARY KEY,
    SHORT_CONTEXT       VARCHAR(2500)   NOT NULL,
    SERIALIZED_CONTEXT  TEXT,
    CONSTRAINT JOB_EXEC_CTX_FK FOREIGN KEY (JOB_EXECUTION_ID)
        REFERENCES BATCH_JOB_EXECUTION (JOB_EXECUTION_ID)
);

CREATE SEQUENCE IF NOT EXISTS BATCH_STEP_EXECUTION_SEQ MAXVALUE 9223372036854775807 NO CYCLE;
CREATE SEQUENCE IF NOT EXISTS BATCH_JOB_EXECUTION_SEQ MAXVALUE 9223372036854775807 NO CYCLE;
CREATE SEQUENCE IF NOT EXISTS BATCH_JOB_INSTANCE_SEQ MAXVALUE 9223372036854775807 NO CYCLE;

-- ============================================================================
-- 2. Configurable Effective-Dated Tax & VAT Rules
-- ============================================================================

CREATE TABLE IF NOT EXISTS tax_rules (
    id                  UUID            NOT NULL,
    organization_id     UUID            NOT NULL,
    code                VARCHAR(64)     NOT NULL,
    name                VARCHAR(150)    NOT NULL,
    description         VARCHAR(500),
    tax_type            VARCHAR(30)     NOT NULL,
    rate_percent        NUMERIC(7,4)    NOT NULL,
    calculation_mode    VARCHAR(20)     NOT NULL DEFAULT 'EXCLUSIVE',
    applies_to_category VARCHAR(30)     NOT NULL DEFAULT 'ALL',
    priority_order      INTEGER         NOT NULL DEFAULT 1,
    effective_from      TIMESTAMPTZ     NOT NULL,
    effective_to        TIMESTAMPTZ,
    active              BOOLEAN         NOT NULL DEFAULT TRUE,
    version             BIGINT          NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ     NOT NULL,
    updated_at          TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_tax_rules PRIMARY KEY (id),
    CONSTRAINT uq_tax_rule_org_code_from UNIQUE (organization_id, code, effective_from),
    CONSTRAINT chk_tax_type CHECK (tax_type IN ('VAT', 'GST', 'SALES_TAX', 'OTHER')),
    CONSTRAINT chk_tax_rate CHECK (rate_percent >= 0 AND rate_percent <= 100),
    CONSTRAINT chk_tax_mode CHECK (calculation_mode IN ('EXCLUSIVE', 'INCLUSIVE')),
    CONSTRAINT chk_tax_category CHECK (
        applies_to_category IN ('ALL', 'RECURRING_FEE', 'USAGE_CHARGE', 'PRORATION_ADJUSTMENT', 'OTHER_CONFIGURED_CHARGE')
    ),
    CONSTRAINT chk_tax_effective CHECK (effective_to IS NULL OR effective_to > effective_from),
    CONSTRAINT chk_tax_priority CHECK (priority_order >= 1)
);

CREATE INDEX IF NOT EXISTS idx_tax_rules_org_effective
    ON tax_rules (organization_id, active, effective_from, effective_to, priority_order);

-- ============================================================================
-- 3. Concurrency-Safe Organization Invoice Sequences
-- ============================================================================

CREATE TABLE IF NOT EXISTS invoice_sequences (
    organization_id UUID            NOT NULL,
    sequence_year   INTEGER         NOT NULL,
    last_value      BIGINT          NOT NULL DEFAULT 0,
    updated_at      TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_invoice_sequences PRIMARY KEY (organization_id, sequence_year),
    CONSTRAINT chk_invoice_seq_val CHECK (last_value >= 0)
);

-- ============================================================================
-- 4. Billing Runs & Partitioned Execution Items
-- ============================================================================

CREATE TABLE IF NOT EXISTS billing_runs (
    id                          UUID            NOT NULL,
    organization_id             UUID            NOT NULL,
    billing_period_start        TIMESTAMPTZ,
    billing_period_end          TIMESTAMPTZ,
    cutoff_timestamp            TIMESTAMPTZ     NOT NULL,
    target_customer_id          UUID,
    target_subscription_id      UUID,
    auto_finalize               BOOLEAN         NOT NULL DEFAULT FALSE,
    spring_batch_job_exec_id    BIGINT,
    idempotency_key             VARCHAR(128),
    status                      VARCHAR(30)     NOT NULL,
    total_eligible              INTEGER         NOT NULL DEFAULT 0,
    processed_count             INTEGER         NOT NULL DEFAULT 0,
    succeeded_count             INTEGER         NOT NULL DEFAULT 0,
    failed_count                INTEGER         NOT NULL DEFAULT 0,
    draft_invoices_created      INTEGER         NOT NULL DEFAULT 0,
    finalized_invoices_created  INTEGER         NOT NULL DEFAULT 0,
    error_summary               VARCHAR(500),
    requested_by                VARCHAR(120),
    scheduled_at                TIMESTAMPTZ,
    started_at                  TIMESTAMPTZ,
    completed_at                TIMESTAMPTZ,
    version                     BIGINT          NOT NULL DEFAULT 0,
    created_at                  TIMESTAMPTZ     NOT NULL,
    updated_at                  TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_billing_runs PRIMARY KEY (id),
    CONSTRAINT chk_billing_run_status CHECK (
        status IN ('CREATED', 'RUNNING', 'COMPLETED', 'PARTIAL_FAILURE', 'FAILED', 'STOPPED')
    ),
    CONSTRAINT chk_billing_run_counts CHECK (
        total_eligible >= 0 AND processed_count >= 0 AND succeeded_count >= 0 AND failed_count >= 0
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_billing_run_idem
    ON billing_runs (organization_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_billing_runs_org_created
    ON billing_runs (organization_id, created_at DESC, id DESC);

CREATE TABLE IF NOT EXISTS billing_run_items (
    id                      UUID            NOT NULL,
    billing_run_id          UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    customer_id             UUID            NOT NULL,
    subscription_id         UUID            NOT NULL,
    subscription_period_id  UUID            NOT NULL,
    pricing_plan_version_id UUID            NOT NULL,
    period_start            TIMESTAMPTZ     NOT NULL,
    period_end              TIMESTAMPTZ     NOT NULL,
    partition_id            INTEGER         NOT NULL,
    status                  VARCHAR(25)     NOT NULL,
    attempt_count           INTEGER         NOT NULL DEFAULT 0,
    invoice_id              UUID,
    error_code              VARCHAR(64),
    error_message           VARCHAR(500),
    processed_at            TIMESTAMPTZ,
    version                 BIGINT          NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ     NOT NULL,
    updated_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_billing_run_items PRIMARY KEY (id),
    CONSTRAINT fk_bri_run FOREIGN KEY (billing_run_id)
        REFERENCES billing_runs (id) ON DELETE CASCADE,
    CONSTRAINT uq_billing_run_item_sub_period UNIQUE (billing_run_id, subscription_id, subscription_period_id),
    CONSTRAINT chk_bri_partition CHECK (partition_id >= 0),
    CONSTRAINT chk_bri_status CHECK (status IN ('PENDING', 'PROCESSING', 'SUCCEEDED', 'FAILED', 'SKIPPED'))
);

CREATE INDEX IF NOT EXISTS idx_billing_run_items_part
    ON billing_run_items (billing_run_id, partition_id, status, id);

CREATE INDEX IF NOT EXISTS idx_billing_run_items_run_status
    ON billing_run_items (billing_run_id, status, id);

-- ============================================================================
-- 5. Invoices, Invoice Lines, Tax Snapshots, Proration Locks & Audit History
-- ============================================================================

CREATE TABLE IF NOT EXISTS invoices (
    id                      UUID            NOT NULL,
    invoice_number          VARCHAR(64),
    organization_id         UUID            NOT NULL,
    customer_id             UUID            NOT NULL,
    subscription_id         UUID            NOT NULL,
    subscription_period_id  UUID            NOT NULL,
    billing_run_id          UUID,
    pricing_plan_id         UUID            NOT NULL,
    pricing_plan_version_id UUID            NOT NULL,
    pricing_calculation_id  UUID,
    invoice_type            VARCHAR(20)     NOT NULL DEFAULT 'PERIODIC',
    currency                VARCHAR(3)      NOT NULL,
    status                  VARCHAR(20)     NOT NULL,
    billing_period_start    TIMESTAMPTZ     NOT NULL,
    billing_period_end      TIMESTAMPTZ     NOT NULL,
    issue_date              TIMESTAMPTZ,
    due_date                TIMESTAMPTZ,
    subtotal_amount         NUMERIC(19,4)   NOT NULL,
    discount_total_amount   NUMERIC(19,4)   NOT NULL DEFAULT 0,
    tax_total_amount        NUMERIC(19,4)   NOT NULL DEFAULT 0,
    grand_total_amount      NUMERIC(19,4)   NOT NULL,
    rounding_mode           VARCHAR(20)     NOT NULL,
    calculation_trace       JSONB           NOT NULL DEFAULT '{}'::jsonb,
    finalized_at            TIMESTAMPTZ,
    voided_at               TIMESTAMPTZ,
    void_reason             VARCHAR(500),
    version                 BIGINT          NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ     NOT NULL,
    updated_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_invoices PRIMARY KEY (id),
    CONSTRAINT fk_inv_sub FOREIGN KEY (subscription_id) REFERENCES subscriptions (id),
    CONSTRAINT fk_inv_period FOREIGN KEY (subscription_period_id) REFERENCES subscription_periods (id),
    CONSTRAINT fk_inv_run FOREIGN KEY (billing_run_id) REFERENCES billing_runs (id),
    CONSTRAINT fk_inv_plan_ver FOREIGN KEY (pricing_plan_version_id) REFERENCES pricing_plan_versions (id),
    CONSTRAINT fk_inv_calc FOREIGN KEY (pricing_calculation_id) REFERENCES pricing_calculations (id),
    CONSTRAINT chk_inv_type CHECK (invoice_type IN ('PERIODIC')),
    CONSTRAINT chk_inv_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_inv_status CHECK (status IN ('DRAFT', 'FINALIZED', 'VOIDED')),
    CONSTRAINT chk_inv_period_window CHECK (billing_period_end > billing_period_start),
    CONSTRAINT chk_inv_discount_non_neg CHECK (discount_total_amount >= 0),
    CONSTRAINT chk_inv_tax_non_neg CHECK (tax_total_amount >= 0),
    CONSTRAINT chk_inv_totals_identity CHECK (
        grand_total_amount = subtotal_amount - discount_total_amount + tax_total_amount
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_invoice_active_sub_period
    ON invoices (subscription_id, subscription_period_id)
    WHERE status IN ('DRAFT', 'FINALIZED');

CREATE UNIQUE INDEX IF NOT EXISTS uq_invoice_org_number
    ON invoices (organization_id, invoice_number)
    WHERE invoice_number IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_invoices_org_cust_created
    ON invoices (organization_id, customer_id, created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_invoices_org_status_created
    ON invoices (organization_id, status, created_at DESC, id DESC);

CREATE TABLE IF NOT EXISTS invoice_lines (
    id                          UUID            NOT NULL,
    invoice_id                  UUID            NOT NULL,
    organization_id             UUID            NOT NULL,
    line_number                 INTEGER         NOT NULL,
    line_type                   VARCHAR(30)     NOT NULL,
    description                 VARCHAR(255)    NOT NULL,
    metric_id                   UUID,
    metric_code                 VARCHAR(100),
    pricing_component_id        UUID,
    pricing_plan_version_id     UUID,
    pricing_calculation_id      UUID,
    pricing_calculation_line_id UUID,
    usage_aggregation_id        UUID,
    usage_aggregation_revision  BIGINT,
    proration_adjustment_id     UUID,
    quantity                    NUMERIC(24,6),
    free_allowance_deducted     NUMERIC(24,6),
    billable_quantity           NUMERIC(24,6),
    unit_price                  NUMERIC(19,6),
    gross_amount                NUMERIC(19,4)   NOT NULL,
    taxable                     BOOLEAN         NOT NULL DEFAULT TRUE,
    tax_amount                  NUMERIC(19,4)   NOT NULL DEFAULT 0,
    net_amount                  NUMERIC(19,4)   NOT NULL,
    currency                    VARCHAR(3)      NOT NULL,
    calculation_metadata        JSONB           NOT NULL DEFAULT '{}'::jsonb,
    created_at                  TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_invoice_lines PRIMARY KEY (id),
    CONSTRAINT fk_il_invoice FOREIGN KEY (invoice_id)
        REFERENCES invoices (id) ON DELETE CASCADE,
    CONSTRAINT uq_invoice_line_num UNIQUE (invoice_id, line_number),
    CONSTRAINT chk_il_line_num CHECK (line_number >= 1),
    CONSTRAINT chk_il_type CHECK (
        line_type IN ('RECURRING_FEE', 'USAGE_CHARGE', 'PRORATION_ADJUSTMENT', 'OTHER_CONFIGURED_CHARGE')
    ),
    CONSTRAINT chk_il_currency CHECK (currency IN ('BDT', 'USD'))
);

CREATE INDEX IF NOT EXISTS idx_invoice_lines_inv
    ON invoice_lines (invoice_id, line_number);

CREATE TABLE IF NOT EXISTS invoice_tax_lines (
    id                          UUID            NOT NULL,
    invoice_id                  UUID            NOT NULL,
    organization_id             UUID            NOT NULL,
    tax_rule_id                 UUID            NOT NULL,
    tax_rule_code_snapshot      VARCHAR(64)     NOT NULL,
    tax_name_snapshot           VARCHAR(150)    NOT NULL,
    tax_type_snapshot           VARCHAR(30)     NOT NULL,
    rate_percent_snapshot       NUMERIC(7,4)    NOT NULL,
    calculation_mode_snapshot   VARCHAR(20)     NOT NULL,
    applicable_category         VARCHAR(30)     NOT NULL,
    taxable_basis_amount        NUMERIC(19,4)   NOT NULL,
    tax_amount                  NUMERIC(19,4)   NOT NULL,
    currency                    VARCHAR(3)      NOT NULL,
    effective_at_used           TIMESTAMPTZ     NOT NULL,
    created_at                  TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_invoice_tax_lines PRIMARY KEY (id),
    CONSTRAINT fk_itl_invoice FOREIGN KEY (invoice_id)
        REFERENCES invoices (id) ON DELETE CASCADE,
    CONSTRAINT fk_itl_tax_rule FOREIGN KEY (tax_rule_id)
        REFERENCES tax_rules (id),
    CONSTRAINT chk_itl_tax_non_neg CHECK (tax_amount >= 0),
    CONSTRAINT chk_itl_currency CHECK (currency IN ('BDT', 'USD'))
);

CREATE INDEX IF NOT EXISTS idx_invoice_tax_lines_inv
    ON invoice_tax_lines (invoice_id);

CREATE TABLE IF NOT EXISTS invoice_proration_consumptions (
    proration_adjustment_id UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    invoice_id              UUID            NOT NULL,
    subscription_id         UUID            NOT NULL,
    consumed_at             TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_invoice_proration_consumptions PRIMARY KEY (proration_adjustment_id),
    CONSTRAINT fk_ipc_proration FOREIGN KEY (proration_adjustment_id)
        REFERENCES proration_adjustments (id),
    CONSTRAINT fk_ipc_invoice FOREIGN KEY (invoice_id)
        REFERENCES invoices (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_ipc_invoice
    ON invoice_proration_consumptions (invoice_id);

CREATE TABLE IF NOT EXISTS invoice_history (
    id              UUID            NOT NULL,
    organization_id UUID            NOT NULL,
    invoice_id      UUID            NOT NULL,
    event_type      VARCHAR(40)     NOT NULL,
    from_status     VARCHAR(20),
    to_status       VARCHAR(20)     NOT NULL,
    actor_user_id   UUID,
    actor_identity  VARCHAR(120)    NOT NULL,
    reason          VARCHAR(500),
    metadata        JSONB           NOT NULL DEFAULT '{}'::jsonb,
    created_at      TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_invoice_history PRIMARY KEY (id),
    CONSTRAINT fk_ih_invoice FOREIGN KEY (invoice_id)
        REFERENCES invoices (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_invoice_history_inv_ts
    ON invoice_history (invoice_id, created_at DESC);

-- ============================================================================
-- 6. Database Trigger Enforcing Finalized Invoice Immutability
-- ============================================================================

CREATE OR REPLACE FUNCTION fn_prevent_finalized_invoice_mutation()
RETURNS TRIGGER AS $$
BEGIN
    IF OLD.status = 'FINALIZED' THEN
        RAISE EXCEPTION 'Finalized invoice % is immutable and cannot be modified or deleted.', OLD.id
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN COALESCE(NEW, OLD);
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_invoices_immutable_finalized ON invoices;
CREATE TRIGGER trg_invoices_immutable_finalized
    BEFORE UPDATE OR DELETE ON invoices
    FOR EACH ROW
    EXECUTE FUNCTION fn_prevent_finalized_invoice_mutation();

CREATE OR REPLACE FUNCTION fn_prevent_finalized_invoice_child_mutation()
RETURNS TRIGGER AS $$
DECLARE
    v_status VARCHAR(20);
    v_inv_id UUID;
BEGIN
    v_inv_id := COALESCE(NEW.invoice_id, OLD.invoice_id);
    SELECT status INTO v_status FROM invoices WHERE id = v_inv_id;
    IF v_status = 'FINALIZED' THEN
        RAISE EXCEPTION 'Cannot mutate or remove children of finalized invoice %.', v_inv_id
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN COALESCE(NEW, OLD);
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_invoice_lines_immutable_finalized ON invoice_lines;
CREATE TRIGGER trg_invoice_lines_immutable_finalized
    BEFORE INSERT OR UPDATE OR DELETE ON invoice_lines
    FOR EACH ROW
    EXECUTE FUNCTION fn_prevent_finalized_invoice_child_mutation();

DROP TRIGGER IF EXISTS trg_invoice_tax_lines_immutable_finalized ON invoice_tax_lines;
CREATE TRIGGER trg_invoice_tax_lines_immutable_finalized
    BEFORE INSERT OR UPDATE OR DELETE ON invoice_tax_lines
    FOR EACH ROW
    EXECUTE FUNCTION fn_prevent_finalized_invoice_child_mutation();
