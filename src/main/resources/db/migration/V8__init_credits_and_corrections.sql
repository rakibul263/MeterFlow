-- Phase 8 Migration: Credit Accounts, Immutable Append-Only Credit Ledger,
-- Credit Grants & FEFO Expiration, Credit Applications & Allocations, Credit Reversals,
-- Credit Notes & Sequential Numbering, Disputes & Correction Approvals, Refund Records,
-- Invoice Credit Summary Guards, and Late-Event Financial Adjustments.

-- ============================================================================
-- 1. Credit Accounts & Append-Only Credit Ledger
-- ============================================================================

CREATE TABLE IF NOT EXISTS credit_accounts (
    id                      UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    customer_id             UUID            NOT NULL,
    currency                VARCHAR(3)      NOT NULL,
    status                  VARCHAR(20)     NOT NULL,
    available_balance_amount NUMERIC(19,4)  NOT NULL DEFAULT 0,
    granted_total_amount    NUMERIC(19,4)   NOT NULL DEFAULT 0,
    purchased_total_amount  NUMERIC(19,4)   NOT NULL DEFAULT 0,
    applied_total_amount    NUMERIC(19,4)   NOT NULL DEFAULT 0,
    reversed_total_amount   NUMERIC(19,4)   NOT NULL DEFAULT 0,
    expired_total_amount    NUMERIC(19,4)   NOT NULL DEFAULT 0,
    adjusted_total_amount   NUMERIC(19,4)   NOT NULL DEFAULT 0,
    version                 BIGINT          NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ     NOT NULL,
    updated_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_credit_accounts PRIMARY KEY (id),
    CONSTRAINT uq_credit_acc_org_cust_curr UNIQUE (organization_id, customer_id, currency),
    CONSTRAINT chk_credit_acc_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_credit_acc_status CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED')),
    CONSTRAINT chk_credit_acc_avail_non_neg CHECK (available_balance_amount >= 0),
    CONSTRAINT chk_credit_acc_granted_non_neg CHECK (granted_total_amount >= 0),
    CONSTRAINT chk_credit_acc_purchased_non_neg CHECK (purchased_total_amount >= 0),
    CONSTRAINT chk_credit_acc_applied_non_neg CHECK (applied_total_amount >= 0),
    CONSTRAINT chk_credit_acc_expired_non_neg CHECK (expired_total_amount >= 0)
);

CREATE INDEX IF NOT EXISTS idx_credit_acc_org_cust
    ON credit_accounts (organization_id, customer_id, currency);

CREATE TABLE IF NOT EXISTS credit_ledger_entries (
    id                      UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    customer_id             UUID            NOT NULL,
    credit_account_id       UUID            NOT NULL,
    transaction_type        VARCHAR(30)     NOT NULL,
    amount                  NUMERIC(19,4)   NOT NULL,
    signed_wallet_delta     NUMERIC(19,4)   NOT NULL,
    balance_after           NUMERIC(19,4)   NOT NULL,
    currency                VARCHAR(3)      NOT NULL,
    reference_type          VARCHAR(50)     NOT NULL,
    reference_id            UUID            NOT NULL,
    reversal_of_entry_id    UUID,
    idempotency_key         VARCHAR(128),
    description             VARCHAR(500)    NOT NULL,
    actor_user_id           UUID,
    actor_identity          VARCHAR(120)    NOT NULL,
    effective_at            TIMESTAMPTZ     NOT NULL,
    metadata                JSONB           NOT NULL DEFAULT '{}'::jsonb,
    created_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_credit_ledger_entries PRIMARY KEY (id),
    CONSTRAINT fk_cle_account FOREIGN KEY (credit_account_id) REFERENCES credit_accounts (id),
    CONSTRAINT fk_cle_reversal_entry FOREIGN KEY (reversal_of_entry_id) REFERENCES credit_ledger_entries (id),
    CONSTRAINT chk_cle_type CHECK (
        transaction_type IN (
            'CREDIT_GRANTED',
            'CREDIT_PURCHASED',
            'CREDIT_APPLIED',
            'CREDIT_REVERSED',
            'CREDIT_EXPIRED',
            'CREDIT_ADJUSTED',
            'CREDIT_NOTE_ISSUED',
            'CREDIT_NOTE_APPLIED',
            'CREDIT_REFUNDED'
        )
    ),
    CONSTRAINT chk_cle_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_cle_amount_pos CHECK (amount > 0),
    CONSTRAINT chk_cle_bal_non_neg CHECK (balance_after >= 0)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_cle_acct_idem
    ON credit_ledger_entries (credit_account_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_cle_org_cust_ts
    ON credit_ledger_entries (organization_id, customer_id, created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_cle_acct_ts
    ON credit_ledger_entries (credit_account_id, created_at DESC, id DESC);

CREATE OR REPLACE FUNCTION fn_prevent_immutable_credit_ledger_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'Credit ledger entry % is append-only and cannot be modified or deleted.', OLD.id
        USING ERRCODE = 'check_violation';
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_credit_ledger_immutable ON credit_ledger_entries;
CREATE TRIGGER trg_credit_ledger_immutable
    BEFORE UPDATE OR DELETE ON credit_ledger_entries
    FOR EACH ROW
    EXECUTE FUNCTION fn_prevent_immutable_credit_ledger_mutation();

-- ============================================================================
-- 2. Credit Grants, Expirations & Funding Sources (FEFO Eligible)
-- ============================================================================

CREATE TABLE IF NOT EXISTS credit_grants (
    id                      UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    customer_id             UUID            NOT NULL,
    credit_account_id       UUID            NOT NULL,
    source_type             VARCHAR(30)     NOT NULL,
    category                VARCHAR(30)     NOT NULL,
    currency                VARCHAR(3)      NOT NULL,
    original_amount         NUMERIC(19,4)   NOT NULL,
    remaining_amount        NUMERIC(19,4)   NOT NULL,
    expired_amount          NUMERIC(19,4)   NOT NULL DEFAULT 0,
    reversed_amount         NUMERIC(19,4)   NOT NULL DEFAULT 0,
    expires_at              TIMESTAMPTZ,
    status                  VARCHAR(25)     NOT NULL,
    external_funding_ref    VARCHAR(150),
    external_confirmed      BOOLEAN         NOT NULL DEFAULT FALSE,
    reference_id            UUID,
    reason                  VARCHAR(500)    NOT NULL,
    actor_user_id           UUID,
    actor_identity          VARCHAR(120)    NOT NULL,
    idempotency_key         VARCHAR(128),
    version                 BIGINT          NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ     NOT NULL,
    updated_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_credit_grants PRIMARY KEY (id),
    CONSTRAINT fk_cg_account FOREIGN KEY (credit_account_id) REFERENCES credit_accounts (id),
    CONSTRAINT chk_cg_source_type CHECK (source_type IN ('GRANT', 'PURCHASED_FUNDING', 'CREDIT_NOTE_CREDIT')),
    CONSTRAINT chk_cg_category CHECK (
        category IN ('PROMOTIONAL', 'COMPENSATION', 'MANUAL_ADJUSTMENT', 'PURCHASED', 'OTHER')
    ),
    CONSTRAINT chk_cg_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_cg_status CHECK (status IN ('ACTIVE', 'DEPLETED', 'EXPIRED', 'PARTIALLY_EXPIRED', 'REVERSED')),
    CONSTRAINT chk_cg_orig_pos CHECK (original_amount > 0),
    CONSTRAINT chk_cg_rem_bounds CHECK (remaining_amount >= 0 AND remaining_amount <= original_amount),
    CONSTRAINT chk_cg_exp_non_neg CHECK (expired_amount >= 0 AND reversed_amount >= 0)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_credit_grants_org_idem
    ON credit_grants (organization_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_credit_grants_fefo
    ON credit_grants (credit_account_id, status, expires_at ASC NULLS LAST, created_at ASC, id ASC);

CREATE INDEX IF NOT EXISTS idx_credit_grants_expirable
    ON credit_grants (expires_at, id)
    WHERE expires_at IS NOT NULL AND remaining_amount > 0 AND status = 'ACTIVE';

CREATE TABLE IF NOT EXISTS credit_expirations (
    id                  UUID            NOT NULL,
    organization_id     UUID            NOT NULL,
    credit_account_id   UUID            NOT NULL,
    credit_grant_id     UUID            NOT NULL,
    expired_amount      NUMERIC(19,4)   NOT NULL,
    currency            VARCHAR(3)      NOT NULL,
    expired_at          TIMESTAMPTZ     NOT NULL,
    policy_name         VARCHAR(50)     NOT NULL,
    ledger_entry_id     UUID            NOT NULL,
    created_at          TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_credit_expirations PRIMARY KEY (id),
    CONSTRAINT fk_ce_account FOREIGN KEY (credit_account_id) REFERENCES credit_accounts (id),
    CONSTRAINT fk_ce_grant FOREIGN KEY (credit_grant_id) REFERENCES credit_grants (id),
    CONSTRAINT fk_ce_ledger FOREIGN KEY (ledger_entry_id) REFERENCES credit_ledger_entries (id),
    CONSTRAINT uq_ce_grant UNIQUE (credit_grant_id),
    CONSTRAINT chk_ce_amount_pos CHECK (expired_amount > 0),
    CONSTRAINT chk_ce_currency CHECK (currency IN ('BDT', 'USD'))
);

-- ============================================================================
-- 3. Invoice Credit Summary Guards & Credit Applications
-- ============================================================================

CREATE TABLE IF NOT EXISTS invoice_credit_summaries (
    invoice_id                  UUID            NOT NULL,
    organization_id             UUID            NOT NULL,
    customer_id                 UUID            NOT NULL,
    currency                    VARCHAR(3)      NOT NULL,
    invoice_subtotal            NUMERIC(19,4)   NOT NULL,
    invoice_tax_total           NUMERIC(19,4)   NOT NULL,
    invoice_grand_total         NUMERIC(19,4)   NOT NULL,
    applied_credit_total        NUMERIC(19,4)   NOT NULL DEFAULT 0,
    credit_note_subtotal        NUMERIC(19,4)   NOT NULL DEFAULT 0,
    credit_note_tax             NUMERIC(19,4)   NOT NULL DEFAULT 0,
    credit_note_total           NUMERIC(19,4)   NOT NULL DEFAULT 0,
    receivable_reduction_cn_total NUMERIC(19,4) NOT NULL DEFAULT 0,
    version                     BIGINT          NOT NULL DEFAULT 0,
    updated_at                  TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_invoice_credit_summaries PRIMARY KEY (invoice_id),
    CONSTRAINT fk_ics_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id),
    CONSTRAINT chk_ics_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_ics_non_neg CHECK (
        invoice_grand_total >= 0
        AND applied_credit_total >= 0
        AND credit_note_subtotal >= 0
        AND credit_note_tax >= 0
        AND credit_note_total >= 0
        AND receivable_reduction_cn_total >= 0
    ),
    CONSTRAINT chk_ics_cn_sub_cap CHECK (credit_note_subtotal <= invoice_subtotal),
    CONSTRAINT chk_ics_cn_tax_cap CHECK (credit_note_tax <= invoice_tax_total),
    CONSTRAINT chk_ics_cn_tot_cap CHECK (credit_note_total <= invoice_grand_total),
    CONSTRAINT chk_ics_app_cap CHECK (applied_credit_total <= (invoice_grand_total - receivable_reduction_cn_total))
);

CREATE TABLE IF NOT EXISTS credit_applications (
    id                  UUID            NOT NULL,
    organization_id     UUID            NOT NULL,
    customer_id         UUID            NOT NULL,
    credit_account_id   UUID            NOT NULL,
    invoice_id          UUID            NOT NULL,
    currency            VARCHAR(3)      NOT NULL,
    applied_amount      NUMERIC(19,4)   NOT NULL,
    reversed_amount     NUMERIC(19,4)   NOT NULL DEFAULT 0,
    status              VARCHAR(25)     NOT NULL,
    ledger_entry_id     UUID            NOT NULL,
    idempotency_key     VARCHAR(128),
    reason              VARCHAR(500),
    actor_user_id       UUID,
    actor_identity      VARCHAR(120)    NOT NULL,
    applied_at          TIMESTAMPTZ     NOT NULL,
    version             BIGINT          NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ     NOT NULL,
    updated_at          TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_credit_applications PRIMARY KEY (id),
    CONSTRAINT fk_ca_account FOREIGN KEY (credit_account_id) REFERENCES credit_accounts (id),
    CONSTRAINT fk_ca_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id),
    CONSTRAINT fk_ca_ledger FOREIGN KEY (ledger_entry_id) REFERENCES credit_ledger_entries (id),
    CONSTRAINT chk_ca_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_ca_status CHECK (status IN ('APPLIED', 'PARTIALLY_REVERSED', 'REVERSED')),
    CONSTRAINT chk_ca_amt_pos CHECK (applied_amount > 0),
    CONSTRAINT chk_ca_rev_bounds CHECK (reversed_amount >= 0 AND reversed_amount <= applied_amount)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_credit_app_org_idem
    ON credit_applications (organization_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_credit_app_invoice
    ON credit_applications (organization_id, invoice_id, created_at DESC);

CREATE TABLE IF NOT EXISTS credit_application_allocations (
    id                      UUID            NOT NULL,
    credit_application_id   UUID            NOT NULL,
    credit_grant_id         UUID            NOT NULL,
    allocated_amount        NUMERIC(19,4)   NOT NULL,
    reversed_amount         NUMERIC(19,4)   NOT NULL DEFAULT 0,
    currency                VARCHAR(3)      NOT NULL,
    created_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_credit_app_allocations PRIMARY KEY (id),
    CONSTRAINT fk_caa_app FOREIGN KEY (credit_application_id) REFERENCES credit_applications (id) ON DELETE CASCADE,
    CONSTRAINT fk_caa_grant FOREIGN KEY (credit_grant_id) REFERENCES credit_grants (id),
    CONSTRAINT chk_caa_amt_pos CHECK (allocated_amount > 0),
    CONSTRAINT chk_caa_rev_bounds CHECK (reversed_amount >= 0 AND reversed_amount <= allocated_amount),
    CONSTRAINT chk_caa_currency CHECK (currency IN ('BDT', 'USD'))
);

CREATE INDEX IF NOT EXISTS idx_caa_app
    ON credit_application_allocations (credit_application_id);

-- ============================================================================
-- 4. Credit Notes & Concurrency-Safe Sequential Numbering
-- ============================================================================

CREATE TABLE IF NOT EXISTS credit_note_sequences (
    organization_id UUID            NOT NULL,
    sequence_year   INTEGER         NOT NULL,
    last_value      BIGINT          NOT NULL DEFAULT 0,
    updated_at      TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_credit_note_sequences PRIMARY KEY (organization_id, sequence_year),
    CONSTRAINT chk_cn_seq_val CHECK (last_value >= 0)
);

CREATE TABLE IF NOT EXISTS credit_notes (
    id                      UUID            NOT NULL,
    credit_note_number      VARCHAR(64),
    organization_id         UUID            NOT NULL,
    customer_id             UUID            NOT NULL,
    invoice_id              UUID            NOT NULL,
    correction_request_id   UUID,
    currency                VARCHAR(3)      NOT NULL,
    settlement_type         VARCHAR(35)     NOT NULL,
    status                  VARCHAR(25)     NOT NULL,
    subtotal_amount         NUMERIC(19,4)   NOT NULL,
    tax_amount              NUMERIC(19,4)   NOT NULL,
    total_amount            NUMERIC(19,4)   NOT NULL,
    reason                  VARCHAR(500)    NOT NULL,
    created_by_user_id      UUID,
    created_by_identity     VARCHAR(120)    NOT NULL,
    approved_by_user_id     UUID,
    approved_by_identity    VARCHAR(120),
    approved_at             TIMESTAMPTZ,
    finalized_at            TIMESTAMPTZ,
    credit_grant_id         UUID,
    ledger_entry_id         UUID,
    idempotency_key         VARCHAR(128),
    version                 BIGINT          NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ     NOT NULL,
    updated_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_credit_notes PRIMARY KEY (id),
    CONSTRAINT fk_cn_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id),
    CONSTRAINT fk_cn_grant FOREIGN KEY (credit_grant_id) REFERENCES credit_grants (id),
    CONSTRAINT fk_cn_ledger FOREIGN KEY (ledger_entry_id) REFERENCES credit_ledger_entries (id),
    CONSTRAINT chk_cn_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_cn_settlement CHECK (
        settlement_type IN ('REDUCE_INVOICE_RECEIVABLE', 'GRANT_TO_CREDIT_ACCOUNT', 'REFUND_ELIGIBLE')
    ),
    CONSTRAINT chk_cn_status CHECK (
        status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'FINALIZED', 'VOIDED')
    ),
    CONSTRAINT chk_cn_amounts CHECK (
        subtotal_amount >= 0 AND tax_amount >= 0 AND total_amount > 0
        AND total_amount = subtotal_amount + tax_amount
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_cn_org_number
    ON credit_notes (organization_id, credit_note_number)
    WHERE credit_note_number IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_cn_org_idem
    ON credit_notes (organization_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_cn_corr_req
    ON credit_notes (correction_request_id)
    WHERE correction_request_id IS NOT NULL AND status <> 'VOIDED';

CREATE INDEX IF NOT EXISTS idx_cn_org_inv
    ON credit_notes (organization_id, invoice_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_cn_org_cust
    ON credit_notes (organization_id, customer_id, created_at DESC);

CREATE TABLE IF NOT EXISTS credit_note_lines (
    id                          UUID            NOT NULL,
    credit_note_id              UUID            NOT NULL,
    organization_id             UUID            NOT NULL,
    line_number                 INTEGER         NOT NULL,
    original_invoice_line_id    UUID,
    description                 VARCHAR(300)    NOT NULL,
    quantity                    NUMERIC(24,6),
    subtotal_amount             NUMERIC(19,4)   NOT NULL,
    tax_amount                  NUMERIC(19,4)   NOT NULL,
    total_amount                NUMERIC(19,4)   NOT NULL,
    tax_rule_id                 UUID,
    tax_rate_snapshot           NUMERIC(7,4),
    currency                    VARCHAR(3)      NOT NULL,
    calculation_metadata        JSONB           NOT NULL DEFAULT '{}'::jsonb,
    created_at                  TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_credit_note_lines PRIMARY KEY (id),
    CONSTRAINT fk_cnl_cn FOREIGN KEY (credit_note_id) REFERENCES credit_notes (id) ON DELETE CASCADE,
    CONSTRAINT fk_cnl_inv_line FOREIGN KEY (original_invoice_line_id) REFERENCES invoice_lines (id),
    CONSTRAINT uq_cn_line_num UNIQUE (credit_note_id, line_number),
    CONSTRAINT chk_cnl_num CHECK (line_number >= 1),
    CONSTRAINT chk_cnl_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_cnl_amounts CHECK (
        subtotal_amount >= 0 AND tax_amount >= 0 AND total_amount > 0
        AND total_amount = subtotal_amount + tax_amount
    )
);

CREATE OR REPLACE FUNCTION fn_prevent_finalized_credit_note_mutation()
RETURNS TRIGGER AS $$
BEGIN
    IF OLD.status = 'FINALIZED' THEN
        RAISE EXCEPTION 'Finalized credit note % is immutable and cannot be modified or deleted.', OLD.id
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN COALESCE(NEW, OLD);
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_credit_notes_immutable_finalized ON credit_notes;
CREATE TRIGGER trg_credit_notes_immutable_finalized
    BEFORE UPDATE OR DELETE ON credit_notes
    FOR EACH ROW
    EXECUTE FUNCTION fn_prevent_finalized_credit_note_mutation();

CREATE OR REPLACE FUNCTION fn_prevent_finalized_credit_note_child_mutation()
RETURNS TRIGGER AS $$
DECLARE
    v_status VARCHAR(25);
    v_cn_id UUID;
BEGIN
    v_cn_id := COALESCE(NEW.credit_note_id, OLD.credit_note_id);
    SELECT status INTO v_status FROM credit_notes WHERE id = v_cn_id;
    IF v_status = 'FINALIZED' THEN
        RAISE EXCEPTION 'Cannot mutate lines of finalized credit note %.', v_cn_id
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN COALESCE(NEW, OLD);
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_credit_note_lines_immutable_finalized ON credit_note_lines;
CREATE TRIGGER trg_credit_note_lines_immutable_finalized
    BEFORE INSERT OR UPDATE OR DELETE ON credit_note_lines
    FOR EACH ROW
    EXECUTE FUNCTION fn_prevent_finalized_credit_note_child_mutation();

-- ============================================================================
-- 5. Disputes, Correction Requests & Approval Audit Trail
-- ============================================================================

CREATE TABLE IF NOT EXISTS disputes (
    id                          UUID            NOT NULL,
    organization_id             UUID            NOT NULL,
    customer_id                 UUID            NOT NULL,
    invoice_id                  UUID            NOT NULL,
    invoice_line_id             UUID,
    category                    VARCHAR(35)     NOT NULL,
    status                      VARCHAR(25)     NOT NULL,
    customer_explanation        VARCHAR(1500)   NOT NULL,
    internal_notes              VARCHAR(1500),
    opened_by_user_id           UUID,
    opened_by_identity          VARCHAR(120)    NOT NULL,
    assigned_reviewer_user_id   UUID,
    assigned_reviewer_identity  VARCHAR(120),
    resolution_outcome          VARCHAR(1000),
    resolved_by_user_id         UUID,
    resolved_by_identity        VARCHAR(120),
    resolved_at                 TIMESTAMPTZ,
    idempotency_key             VARCHAR(128),
    version                     BIGINT          NOT NULL DEFAULT 0,
    created_at                  TIMESTAMPTZ     NOT NULL,
    updated_at                  TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_disputes PRIMARY KEY (id),
    CONSTRAINT fk_disp_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id),
    CONSTRAINT fk_disp_line FOREIGN KEY (invoice_line_id) REFERENCES invoice_lines (id),
    CONSTRAINT chk_disp_category CHECK (
        category IN ('INCORRECT_USAGE', 'INCORRECT_PRICING', 'DUPLICATE_CHARGE', 'INCORRECT_TAX', 'SUBSCRIPTION_ERROR', 'OTHER')
    ),
    CONSTRAINT chk_disp_status CHECK (
        status IN ('OPEN', 'UNDER_REVIEW', 'NEEDS_INFORMATION', 'RESOLVED', 'REJECTED', 'CLOSED')
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_disputes_org_idem
    ON disputes (organization_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_disputes_org_status
    ON disputes (organization_id, status, created_at DESC);

CREATE TABLE IF NOT EXISTS dispute_history (
    id              UUID            NOT NULL,
    organization_id UUID            NOT NULL,
    dispute_id      UUID            NOT NULL,
    event_type      VARCHAR(40)     NOT NULL,
    from_status     VARCHAR(25),
    to_status       VARCHAR(25)     NOT NULL,
    actor_user_id   UUID,
    actor_identity  VARCHAR(120)    NOT NULL,
    reason          VARCHAR(1000),
    metadata        JSONB           NOT NULL DEFAULT '{}'::jsonb,
    created_at      TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_dispute_history PRIMARY KEY (id),
    CONSTRAINT fk_dh_dispute FOREIGN KEY (dispute_id) REFERENCES disputes (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_dispute_history_ts
    ON dispute_history (dispute_id, created_at DESC, id DESC);

CREATE TABLE IF NOT EXISTS correction_requests (
    id                          UUID            NOT NULL,
    organization_id             UUID            NOT NULL,
    customer_id                 UUID            NOT NULL,
    invoice_id                  UUID            NOT NULL,
    dispute_id                  UUID,
    target_line_ids             JSONB           NOT NULL DEFAULT '[]'::jsonb,
    target_line_scope           VARCHAR(160)    NOT NULL,
    currency                    VARCHAR(3)      NOT NULL,
    settlement_type             VARCHAR(35)     NOT NULL,
    proposed_subtotal_amount    NUMERIC(19,4)   NOT NULL,
    proposed_tax_amount         NUMERIC(19,4)   NOT NULL,
    proposed_total_amount       NUMERIC(19,4)   NOT NULL,
    reason                      VARCHAR(500)    NOT NULL,
    supporting_evidence         JSONB           NOT NULL DEFAULT '{}'::jsonb,
    status                      VARCHAR(25)     NOT NULL,
    created_by_user_id          UUID,
    created_by_identity         VARCHAR(120)    NOT NULL,
    reviewed_by_user_id         UUID,
    reviewed_by_identity        VARCHAR(120),
    reviewed_at                 TIMESTAMPTZ,
    review_notes                VARCHAR(500),
    resulting_credit_note_id    UUID,
    executed_at                 TIMESTAMPTZ,
    idempotency_key             VARCHAR(128),
    version                     BIGINT          NOT NULL DEFAULT 0,
    created_at                  TIMESTAMPTZ     NOT NULL,
    updated_at                  TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_correction_requests PRIMARY KEY (id),
    CONSTRAINT fk_cr_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id),
    CONSTRAINT fk_cr_dispute FOREIGN KEY (dispute_id) REFERENCES disputes (id),
    CONSTRAINT chk_cr_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_cr_settlement CHECK (
        settlement_type IN ('REDUCE_INVOICE_RECEIVABLE', 'GRANT_TO_CREDIT_ACCOUNT', 'REFUND_ELIGIBLE')
    ),
    CONSTRAINT chk_cr_status CHECK (status IN ('PENDING_REVIEW', 'APPROVED', 'REJECTED', 'EXECUTED')),
    CONSTRAINT chk_cr_amounts CHECK (
        proposed_subtotal_amount >= 0 AND proposed_tax_amount >= 0 AND proposed_total_amount > 0
        AND proposed_total_amount = proposed_subtotal_amount + proposed_tax_amount
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_corr_active_invoice_scope
    ON correction_requests (invoice_id, target_line_scope)
    WHERE status IN ('PENDING_REVIEW', 'APPROVED');

CREATE UNIQUE INDEX IF NOT EXISTS uq_corr_org_idem
    ON correction_requests (organization_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_corr_org_status
    ON correction_requests (organization_id, status, created_at DESC);

CREATE TABLE IF NOT EXISTS correction_approvals (
    id                      UUID            NOT NULL,
    organization_id         UUID            NOT NULL,
    correction_request_id   UUID            NOT NULL,
    decision                VARCHAR(20)     NOT NULL,
    actor_user_id           UUID,
    actor_identity          VARCHAR(120)    NOT NULL,
    comment                 VARCHAR(500),
    decided_at              TIMESTAMPTZ     NOT NULL,
    created_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_correction_approvals PRIMARY KEY (id),
    CONSTRAINT fk_ca_corr_req FOREIGN KEY (correction_request_id) REFERENCES correction_requests (id) ON DELETE CASCADE,
    CONSTRAINT chk_ca_decision CHECK (decision IN ('APPROVED', 'REJECTED'))
);

-- ============================================================================
-- 6. Financial Reversals, Refund Records & Late-Event Adjustments
-- ============================================================================

CREATE TABLE IF NOT EXISTS credit_reversals (
    id                  UUID            NOT NULL,
    organization_id     UUID            NOT NULL,
    customer_id         UUID            NOT NULL,
    credit_account_id   UUID            NOT NULL,
    target_type         VARCHAR(30)     NOT NULL,
    target_id           UUID            NOT NULL,
    reversal_amount     NUMERIC(19,4)   NOT NULL,
    currency            VARCHAR(3)      NOT NULL,
    ledger_entry_id     UUID,
    reason              VARCHAR(500)    NOT NULL,
    actor_user_id       UUID,
    actor_identity      VARCHAR(120)    NOT NULL,
    idempotency_key     VARCHAR(128),
    reversed_at         TIMESTAMPTZ     NOT NULL,
    created_at          TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_credit_reversals PRIMARY KEY (id),
    CONSTRAINT fk_crev_account FOREIGN KEY (credit_account_id) REFERENCES credit_accounts (id),
    CONSTRAINT fk_crev_ledger FOREIGN KEY (ledger_entry_id) REFERENCES credit_ledger_entries (id),
    CONSTRAINT chk_crev_target CHECK (target_type IN ('CREDIT_GRANT', 'CREDIT_APPLICATION', 'CREDIT_NOTE')),
    CONSTRAINT chk_crev_amount_pos CHECK (reversal_amount > 0),
    CONSTRAINT chk_crev_currency CHECK (currency IN ('BDT', 'USD'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_crev_org_idem
    ON credit_reversals (organization_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_crev_target
    ON credit_reversals (organization_id, target_type, target_id);

CREATE TABLE IF NOT EXISTS refund_records (
    id                  UUID            NOT NULL,
    organization_id     UUID            NOT NULL,
    customer_id         UUID            NOT NULL,
    invoice_id          UUID            NOT NULL,
    credit_note_id      UUID            NOT NULL,
    currency            VARCHAR(3)      NOT NULL,
    refund_amount       NUMERIC(19,4)   NOT NULL,
    status              VARCHAR(20)     NOT NULL,
    ledger_entry_id     UUID,
    reason              VARCHAR(500)    NOT NULL,
    actor_user_id       UUID,
    actor_identity      VARCHAR(120)    NOT NULL,
    idempotency_key     VARCHAR(128),
    created_at          TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_refund_records PRIMARY KEY (id),
    CONSTRAINT fk_rr_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id),
    CONSTRAINT fk_rr_cn FOREIGN KEY (credit_note_id) REFERENCES credit_notes (id),
    CONSTRAINT fk_rr_ledger FOREIGN KEY (ledger_entry_id) REFERENCES credit_ledger_entries (id),
    CONSTRAINT uq_refund_cn UNIQUE (credit_note_id),
    CONSTRAINT chk_rr_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_rr_amount_pos CHECK (refund_amount > 0),
    CONSTRAINT chk_rr_status CHECK (status IN ('RECORDED', 'CANCELLED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_refund_org_idem
    ON refund_records (organization_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE TABLE IF NOT EXISTS late_event_adjustments (
    id                                  UUID            NOT NULL,
    organization_id                     UUID            NOT NULL,
    customer_id                         UUID            NOT NULL,
    subscription_id                     UUID            NOT NULL,
    subscription_period_id              UUID            NOT NULL,
    original_invoice_id                 UUID            NOT NULL,
    original_pricing_plan_version_id    UUID            NOT NULL,
    original_pricing_calculation_id     UUID,
    resulting_pricing_calculation_id    UUID,
    aggregation_revision_signature      VARCHAR(200)    NOT NULL,
    currency                            VARCHAR(3)      NOT NULL,
    original_subtotal                   NUMERIC(19,4)   NOT NULL,
    recalculated_subtotal               NUMERIC(19,4)   NOT NULL,
    net_subtotal_delta                  NUMERIC(19,4)   NOT NULL,
    tax_delta                           NUMERIC(19,4)   NOT NULL,
    net_total_delta                     NUMERIC(19,4)   NOT NULL,
    adjustment_direction                VARCHAR(10)     NOT NULL,
    status                              VARCHAR(30)     NOT NULL,
    resulting_credit_note_id            UUID,
    evidence_payload                    JSONB           NOT NULL DEFAULT '{}'::jsonb,
    detected_at                         TIMESTAMPTZ     NOT NULL,
    settled_at                          TIMESTAMPTZ,
    idempotency_key                     VARCHAR(128),
    version                             BIGINT          NOT NULL DEFAULT 0,
    created_at                          TIMESTAMPTZ     NOT NULL,
    updated_at                          TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_late_event_adjustments PRIMARY KEY (id),
    CONSTRAINT fk_lea_orig_inv FOREIGN KEY (original_invoice_id) REFERENCES invoices (id),
    CONSTRAINT fk_lea_cn FOREIGN KEY (resulting_credit_note_id) REFERENCES credit_notes (id),
    CONSTRAINT uq_late_adj_invoice_sig UNIQUE (original_invoice_id, aggregation_revision_signature),
    CONSTRAINT chk_lea_currency CHECK (currency IN ('BDT', 'USD')),
    CONSTRAINT chk_lea_dir CHECK (adjustment_direction IN ('DEBIT', 'CREDIT', 'ZERO')),
    CONSTRAINT chk_lea_status CHECK (
        status IN ('DETECTED', 'APPLIED_TO_CREDIT_NOTE', 'QUEUED_FOR_NEXT_INVOICE', 'SETTLED', 'IGNORED_ZERO')
    )
);

CREATE INDEX IF NOT EXISTS idx_lea_org_inv
    ON late_event_adjustments (organization_id, original_invoice_id, detected_at DESC);

CREATE INDEX IF NOT EXISTS idx_lea_org_sub
    ON late_event_adjustments (organization_id, subscription_id, status, detected_at DESC);
