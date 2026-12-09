# MeterFlow — Phase 10 Database Schema Changes (`V10`)

Implemented in [V10__init_payments_and_dunning.sql](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/db/migration/V10__init_payments_and_dunning.sql) without altering already-applied `V1`–`V9` migrations.

## 1. Tables Added in `V10`

| Table | Purpose | Key Constraints & Partial Indexes |
|---|---|---|
| `customer_payment_accounts` | Per-`(organization_id, customer_id)` standing & hold flags | `uq_cpa_org_cust UNIQUE (organization_id, customer_id)`, `chk_cpa_status IN ('ACTIVE','PAST_DUE','SUSPENDED')`, `version BIGINT` |
| `customer_payment_status_history` | Append-only customer standing audit trail | `fk_cpsh_account`, `idx_cpsh_org_cust_ts` |
| `invoice_payment_statuses` | Operational settlement balance projection preserving `invoices` immutability | `pk_invoice_payment_statuses`, `fk_ips_invoice`, `net_payable_after_credits <= invoice_grand_total`, `outstanding_amount >= 0` |
| `payments` | Financial collection transactions (`NUMERIC(19,4)`, `BDT`/`USD`) | `uq_payments_org_idempotency` (partial not-null), `uq_payments_one_inflight_invoice` (`WHERE status IN ('PENDING','PROCESSING','REQUIRES_REVIEW')`) |
| `payment_attempts` | Append-only provider execution attempts | `uq_pay_attempt_num UNIQUE (payment_id, attempt_number)`, JSONB `provider_metadata` |
| `dunning_records` | Overdue invoice dunning tracker (`PAST_DUE \| RETRYING \| SUSPENDED \| RECOVERED \| WRITTEN_OFF`) | `uq_dunning_active_invoice` (`WHERE state IN ('PAST_DUE','RETRYING','SUSPENDED')`), `idx_dunning_org_cust_state` |
| `payment_retries` | Persistent Day 1 / Day 3 / Day 7 retry queue | `uq_retry_dunning_day UNIQUE (dunning_record_id, retry_day_offset)`, partial index `idx_payment_retries_due` (`WHERE status = 'SCHEDULED'`) |
| `dunning_history` | Immutable audit history of dunning lifecycle transitions | `fk_dh_dunning`, `idx_dunning_history_rec_ts` |

## 2. Precision & Financial Integrity

- All monetary amounts use `NUMERIC(19, 4)` (`ADR-004`).
- `invoices`, `invoice_lines`, and `invoice_tax_lines` remain untouched by payments, keeping Phase 7's `trg_invoices_immutable_finalized` database trigger intact.
