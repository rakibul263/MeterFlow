# Database Architectural Decisions, Critical Constraints & Indexing Strategy

This document specifies MeterFlow's foundational PostgreSQL architectural rules, the four critical financial/idempotency uniqueness constraints, indexing discipline, pagination policies, and retention governance.

---

## 1. Foundational Database Design Decisions

### UUID Strategy — Time-Ordered UUIDv7
- **Decision**: All table primary keys use `UUID` generated in Java as **time-ordered UUIDv7** (RFC 9562), NOT random UUIDv4 and NOT database `BIGSERIAL` sequences exposed externally.
- **Justification**:
  - Random UUIDv4 degrades B-tree index locality under 2,000+ inserts/sec, causing random disk page splits and heavy WAL write amplification on an 8 GB laptop.
  - UUIDv7 embeds a 48-bit millisecond timestamp prefix, producing **monotonically increasing B-tree inserts** comparable to `BIGSERIAL` while remaining safe to pre-generate inside Java batch pipelines without DB sequence round-trips and non-enumerable in public REST URLs (protecting against IDOR enumeration).

### Timestamp & UTC Storage Strategy
- **Decision**: Every timestamp column is defined as PostgreSQL `TIMESTAMPTZ`, and the JVM (`TimeZone.setDefault(TimeZone.getTimeZone("UTC"))`), Hibernate (`hibernate.jdbc.time_zone=UTC`), and PostgreSQL session (`SET TIME ZONE 'UTC'`) operate exclusively in **UTC**.
- **Justification**: Billing period boundaries (`[period_start, period_end)`), proration fractions, and the `72-hour` late-event grace window must be immune to Daylight Saving Time transitions and server timezone differences.

### Monetary Precision & Currency Representation
- **Monetary amounts (`invoices`, `invoice_lines`, `credit_accounts`, `credit_transactions`, `payments`, `credit_notes`)**: `NUMERIC(19, 4)` (supports up to 15 integer digits plus 4 fractional decimal places; stored amounts are rounded to currency minor scale `2` via `HALF_EVEN`, leaving 2 guard digits for diagnostic/audit storage where needed).
- **Unit rates & tier prices (`charge_configurations`, `pricing_tiers`)**: `NUMERIC(19, 6)` (supports sub-cent / sub-paisa micro-pricing like `$0.000250` per API call).
- **Usage quantities (`usage_events`, `usage_aggregations`)**: `NUMERIC(24, 6)` (supports massive integer counts as well as fractional compute units).
- **Tax rates (`tax_rules`)**: `NUMERIC(7, 4)` (e.g., `15.0000` for `15%`).
- **Currency Representation**: `CHAR(3)` ISO 4217 code (`'BDT'` or `'USD'`) constrained by `CHECK (currency IN ('BDT', 'USD'))`.

### Optimistic Locking
- Mutable financial and stateful entities (`customers`, `subscriptions`, `invoices`, `credit_accounts`, `payments`, `dunning_records`, `usage_aggregations`, `metric_definitions`, `pricing_plan_versions`) include `version BIGINT NOT NULL DEFAULT 0` mapped to JPA `@Version`.
- Concurrent modifications (e.g., simultaneous subscription upgrade and cancellation, or concurrent credit debit) fail fast with `OptimisticLockingFailureException`, triggering a bounded retry or returning HTTP `409 Conflict` rather than silently overwriting balances.

---

## 2. Critical Uniqueness Rules (Financial & Idempotency Guarantees)

### Rule 1 — Usage Event Idempotency
```sql
ALTER TABLE usage_events
    ADD CONSTRAINT uq_usage_events_customer_idempotency
    UNIQUE (customer_id, idempotency_key);
```
- **Guarantee**: A usage event for the same customer with the same `idempotency_key` can **never** be persisted twice, even under parallel HTTP retries or network timeouts.
- **Ingestion Execution**: Batch ingestion executes `INSERT INTO usage_events (...) VALUES ... ON CONFLICT (customer_id, idempotency_key) DO NOTHING RETURNING id, idempotency_key`. Only inserted rows trigger `outbox_events`. Conflicted keys are queried back to differentiate idempotent replay (`payload_hash` matches -> `DUPLICATE_IGNORED`) vs conflicting key reuse (`payload_hash` differs -> `IDEMPOTENCY_CONFLICT`).

### Rule 2 — Single Finalized Periodic Invoice Per Subscription & Billing Period
```sql
CREATE UNIQUE INDEX uq_finalized_periodic_invoice
    ON invoices (subscription_id, billing_period_id)
    WHERE invoice_type = 'PERIODIC' AND status = 'FINALIZED';

CREATE UNIQUE INDEX uq_active_draft_periodic_invoice
    ON invoices (subscription_id, billing_period_id)
    WHERE invoice_type = 'PERIODIC' AND status = 'DRAFT';
```
- **Guarantee**: A subscription can **never** receive duplicate finalized periodic invoices (nor two concurrent draft invoices) for the same `billing_period_id`, even if a Spring Batch job crashes mid-chunk, is manually triggered twice concurrently, or restarts across partition boundaries.
- **Note**: Post-finalization corrections use `credit_notes`, `invoice_adjustments`, or `usage_adjustments` rolled onto subsequent invoices — never a second finalized periodic invoice for the same period.

### Rule 3 — Single Logical Webhook Delivery Per Event & Endpoint
```sql
ALTER TABLE webhook_deliveries
    ADD CONSTRAINT uq_wh_delivery_event_endpoint
    UNIQUE (webhook_event_id, webhook_endpoint_id);
```
- **Guarantee**: At-least-once Spring Modulith listener retries or outbox replays cannot spawn duplicate logical `webhook_deliveries` for the same `(event, endpoint)` pair.
- **Manual Replay Semantics**: Replaying a failed or dead-letter delivery reuses the existing `WebhookDelivery` row (`status = 'PENDING'`, `next_retry_at = NOW()`) and appends a new row to `webhook_attempts (webhook_delivery_id, attempt_number)` (`UNIQUE (webhook_delivery_id, attempt_number)`).

### Rule 4 — Idempotent Credit Transaction Per Invoice Operation
```sql
ALTER TABLE credit_transactions
    ADD CONSTRAINT uq_credit_tx_invoice_operation
    UNIQUE (reference_type, reference_id, transaction_type);

ALTER TABLE credit_transactions
    ADD CONSTRAINT uq_credit_tx_account_idempotency
    UNIQUE (credit_account_id, idempotency_key);
```
- **Guarantee**: Prepaid credit deduction (`reference_type = 'INVOICE'`, `reference_id = invoice_id`, `transaction_type = 'INVOICE_APPLICATION'`) or credit note funding (`reference_type = 'CREDIT_NOTE'`, `reference_id = credit_note_id`, `transaction_type = 'CREDIT_NOTE_GRANT'`) can execute **at most once** per invoice or credit note operation. Combined with `CHECK (balance_amount >= 0)` on `credit_accounts`, double credit application or negative balance drift under batch restarts is mathematically impossible.

---

## 3. Index Strategy (Write Throughput vs Read Latency)

1. **Minimal Indexes on Hot-Write Tables (`usage_events`, `outbox_events`)**:
   - `usage_events` keeps strictly **3 indexes**: PK (`id`), `uq_usage_events_customer_idempotency (customer_id, idempotency_key)`, and `idx_usage_events_customer_metric_ts (customer_id, metric_code, event_timestamp)` (plus tiny partial index `WHERE processing_status = 'PENDING'`).
   - **No GIN index** on `usage_events.properties`: avoids expensive inverted-index updates at 2,000 EPS (filters execute in Java inside async outbox consumers).
2. **Partial Indexes for Queue & Poller Efficiency**:
   - `outbox_events`: `WHERE status = 'PENDING'` keeps the polling B-tree tiny (hundreds of rows instead of millions), avoiding sequential scans during `FOR UPDATE SKIP LOCKED`.
   - `payment_retries`: `WHERE status = 'SCHEDULED'`.
   - `webhook_deliveries`: `WHERE status IN ('PENDING', 'FAILED_RETRYING')`.
   - `usage_adjustments`: `WHERE status = 'PENDING_INVOICE'`.
3. **Covering/Composite Indexes for Billing Batch**:
   - `usage_aggregations (subscription_id, billing_period_id)` allows Spring Batch workers to fetch all metric totals for a customer period in one index range scan.
   - `billing_run_customers (billing_run_id, partition_id, status)` supports zero-contention partitioned chunk reading.

---

## 4. Pagination Strategy

1. **Standard Offset/Page Pagination (`Pageable`)**:
   - Used for administrative catalogs and moderate datasets (`customers`, `pricing_plans`, `invoices`, `credit_transactions`, `webhook_deliveries`, `billing_runs`) with hard cap `size <= 100` (`default = 20`) and deterministic sort tie-breakers (`created_at DESC, id DESC`).
2. **Keyset (Cursor) Pagination for Large Event Ledgers (`usage_events`)**:
   - Offset pagination (`OFFSET 500000`) degrades linearly on `usage_events`.
   - `GET /api/v1/customers/{id}/usage-events` uses keyset cursor `(afterTimestamp, afterId)` backed by `idx_usage_events_customer_metric_ts`, delivering constant `O(log N)` page latency even across 1,000,000+ rows.

---

## 5. Data Retention & Archival Policy

| Table Class | Hot PostgreSQL Retention | Archival / Housekeeping Strategy |
|---|---|---|
| **Immutable Financial Records** (`invoices`, `invoice_lines`, `invoice_line_event_references`, `credit_notes`, `invoice_adjustments`, `credit_accounts`, `credit_transactions`, `payments`, `payment_attempts`, `subscription_history`, `audit_logs`) | `>= 7 years` (minimum statutory audit horizon) | Append-only; never hard-deleted. |
| **Aggregations & Plans** (`usage_aggregations`, `pricing_plan_versions`, `tax_rules`) | Permanent while referenced (`>= 7 years`) | Immutable snapshots retained to support historical simulation and invoice traceability. |
| **Raw Telemetry** (`usage_events`) | `90–180 days` hot | Designed for future PostgreSQL declarative monthly range partitioning on `event_timestamp`; old partitions detach/archive cleanly without table locks. |
| **Transient Ephemeral State** (`outbox_events` PUBLISHED, `event_publication` completed, `usage_aggregation_distinct_values` post-grace, expired `idempotency_records`) | `7–90 days` | Scheduled batched `DELETE ... LIMIT 5000` maintenance jobs keep table bloat minimal on an 8 GB laptop. |
