# Functional Requirements Analysis (FR1–FR10)

This document provides a granular architectural analysis of every functional requirement for **MeterFlow**, resolving the engineering design questions that constrain the data model, module boundaries, API contracts, and runtime behavior.

---

## FR1 — Event Ingestion

### Specification Summary
- Accept up to **1,000 usage events per batch request** (`POST /api/v1/usage-events/batch`).
- Required attributes per event: `customerId` (or customer external reference mapped to `customer_id`), `metricCode`, `quantity`, `eventTimestamp` (UTC ISO-8601), `idempotencyKey`, and `properties` (key-value JSON attributes such as `region`, `api_endpoint`, custom metadata).
- Duplicate events must be ignored without double-billing.
- Events can arrive out of order or late; events arriving **up to 72 hours after a billing period closes** must be billed as adjustments.
- Ingestion availability and latency must remain insulated from concurrent billing batch jobs.

### Architectural Resolution of FR1 Design Questions

#### 1. How will idempotency work?
- Idempotency is scoped strictly to **`(customer_id, idempotency_key)`** — ensuring two distinct customers using the same client-generated UUID or request ID never collide, while preventing duplicate acceptance for the same customer.
- Each incoming event computes a canonical SHA-256 **`payload_hash`** over `(customer_id, metric_code, normalized quantity, event_timestamp_utc, canonicalized properties)`.
- Three outcomes are distinguished:
  1. **New `(customer_id, idempotency_key)`**: Event is persisted in `usage_events` (`status = PENDING`) and an `outbox_events` row is written in the same database transaction.
  2. **Existing key + matching `payload_hash`**: Event is treated as a safe idempotent replay (`DUPLICATE_IGNORED`); no new `usage_events` row or `outbox_events` row is emitted.
  3. **Existing key + mismatched `payload_hash`**: Event is rejected for that item (`IDEMPOTENCY_CONFLICT`), protecting against client bugs reusing an idempotency key with altered quantity or timestamp.

#### 2. Which database constraints will prevent duplicates?
- Primary hot-path constraint on `usage_events`:
  `CONSTRAINT uq_usage_events_customer_idempotency UNIQUE (customer_id, idempotency_key)`
- Concurrent threads sending the same `(customer_id, idempotency_key)` execute batched JDBC `INSERT INTO usage_events (...) ON CONFLICT (customer_id, idempotency_key) DO NOTHING RETURNING id, idempotency_key`. PostgreSQL's unique index lock serializes the race; exactly one transaction inserts and receives the row in `RETURNING`, and only that transaction creates the corresponding `outbox_events` entry.
- The losing concurrent transaction inspects existing rows for those conflicted keys to classify `DUPLICATE_IGNORED` vs `IDEMPOTENCY_CONFLICT`.

#### 3. How will batch validation work?
- Two-tier validation:
  1. **Envelope-level (fail-fast)**: Payload must be valid JSON, contain between `1` and `1,000` items (`400 Bad Request` / `422 Unprocessable Entity` if empty or `> 1,000`), and caller must be authorized for the target `customerId`(s).
  2. **Item-level (non-blocking for valid items)**: Each item validates non-blank `idempotencyKey` (max 128 chars), valid `customerId` (active/non-closed customer), valid `metricCode` (known active `MetricDefinition` cached in memory/Redis), finite non-negative `quantity` (or signed if metric allows; negative usage blocked by default unless adjustment), valid `eventTimestamp` (not unreasonably far in the future, e.g., `<= now + 5 minutes` clock skew allowance), and valid JSON `properties` object.

#### 4. How will partial acceptance work?
- Valid items within a batch are persisted atomically even if sibling items fail validation or hit `IDEMPOTENCY_CONFLICT`.
- Response status semantics:
  - All items accepted or cleanly deduplicated (`rejectedCount == 0`): **`202 Accepted`** (signalling durable ingestion into PostgreSQL + asynchronous downstream aggregation).
  - Mixed batch (`acceptedCount + duplicateCount > 0` and `rejectedCount > 0`) or all rejected at item level: **`207 Multi-Status`** (with summary counters `acceptedCount`, `duplicateCount`, `rejectedCount` and an itemized `results[]` array containing `index`, `idempotencyKey`, `status` (`ACCEPTED | DUPLICATE_IGNORED | REJECTED`), optional `eventId`, and RFC 9457 error detail for rejected items).
  - Structural batch error (`0` or `> 1,000` events, malformed JSON): **`400 Bad Request`** or **`422 Unprocessable Entity`**.

#### 5. How will events be processed asynchronously?
- The ingestion HTTP request commits ONLY `usage_events` + `outbox_events` (`event_type = USAGE_EVENTS_INGESTED_BATCH` or per-event outbox entries batched by customer/chunk) and returns immediately.
- Background `OutboxDispatcher` workers poll/claim `outbox_events` using `SELECT ... FOR UPDATE SKIP LOCKED` in small batches (e.g., 100–250 events), evaluate metric filters, update `usage_aggregations`, assign billing periods, detect late arrivals, publish internal `UsageAggregatedEvent`, and mark `usage_events.processing_status = PROCESSED` (or `LATE_ADJUSTMENT` / `EXPIRED_BEYOND_GRACE`).

#### 6. How will late events be identified?
- During asynchronous processing, the worker resolves the subscription's `SubscriptionPeriod` matching `period_start <= event.event_timestamp < period_end`.
- If that period's status is `OPEN` (or `INVOICED` not yet finalized / before cutoff), the event is **on-time** and folds into `usage_aggregations`.
- If the period is already `CLOSED_IN_GRACE` / `FINALIZED` (i.e., `event.event_timestamp < current_open_period_start` and the original period's invoice is `FINALIZED`):
  - If `event.received_at <= original_period_end + 72 hours`, the event is classified as **`LATE_WITHIN_GRACE` (`LATE_ADJUSTMENT`)**.

#### 7. What happens to events arriving beyond 72 hours?
- If `event.received_at > original_period_end + 72 hours`:
  - **Policy**: The event IS persisted in `usage_events` with `processing_status = EXPIRED_BEYOND_GRACE` (preserving idempotency if retried and maintaining a complete audit trail).
  - It is **NOT** automatically billed, does **NOT** create a `UsageAdjustment`, and does **NOT** alter any invoice.
  - A Micrometer counter (`meterflow.ingestion.events.expired_beyond_grace`) and an audit/exception visibility query allow operators to inspect late drops and issue a manual `InvoiceAdjustment` only if contractually agreed.

#### 8. How will event ingestion remain independent of invoice generation?
- **Table & lock isolation**: Ingestion endpoints write strictly to `usage_events` and `outbox_events`. They never acquire locks on `invoices`, `billing_runs`, `billing_run_customers`, or `usage_aggregations`.
- **Snapshot cutoff isolation**: A `BillingRun` captures a deterministic `cutoff_timestamp` at job start and aggregates/bills events satisfying `event_timestamp < period_end AND received_at <= cutoff_timestamp`. Events ingested *during* the billing run have `received_at > cutoff_timestamp` and are seamlessly processed afterward as either next-period events or 72-hour late adjustments without blocking ingestion HTTP threads.
- **Connection pool partitioning**: HikariCP pool sizing and Spring Batch worker thread limits reserve connection capacity for the web/ingestion tier (see [ADR-005](../adr/ADR-005-spring-batch-restartability.md)).

---

## FR2 — Billable Metrics

### Specification Summary
- Supported aggregation types: `SUM`, `COUNT`, `MAXIMUM`, `UNIQUE_COUNT`, `LATEST_VALUE`.
- Supported dynamic filters: `region`, `api_endpoint`, `event_properties`, and arbitrary custom attributes.
- Metric definitions must be modifiable by configuration without editing core aggregation code.

### Configurable Metric Definition Model
- **`MetricDefinition`**:
  - `code` (immutable business identifier once referenced, e.g., `api_requests`, `compute_gb_seconds`, `active_seats`).
  - `aggregationType`: `SUM | COUNT | MAXIMUM | UNIQUE_COUNT | LATEST_VALUE`.
  - `valueProperty`: JSON path or top-level property to extract numeric value (defaults to `usage_events.quantity` if null; allows measuring an attribute inside `properties` when desired).
  - `uniqueKeyProperty`: required when `aggregationType == UNIQUE_COUNT` (e.g., `properties.user_id` or `properties.device_id`).
- **`MetricFilter`** (0..N predicates attached to a `MetricDefinition`, evaluated with logical `AND`):
  - `filterField`: `region`, `api_endpoint`, or `properties.<attribute_name>`.
  - `operator`: `EQ`, `NEQ`, `IN`, `NOT_IN`, `PREFIX`, `EXISTS`, `GT`, `LT`.
  - `filterValue` (`JSONB`): scalar or array operand.
- **Zero-code-change configuration**:
  - `MetricFilterEvaluator` evaluates `MetricFilter` predicates dynamically in Java in memory against the already-fetched `UsageEvent` DTO inside the async worker, and `MetricAggregatorStrategy` dispatches on `aggregationType`.
  - Multiple metrics can point to the same raw `metricCode` stream (or distinct `metricCode`s with variant filter predicates) by registering a `MetricDefinition` with `source_event_name` / `metric_code` and filter rules in PostgreSQL. (Note: clarifying whether 1 `metricCode` maps 1:1 to `MetricDefinition` or `1:N` via `event_name` is captured in [Open Technical Questions](../decisions/open-technical-questions.md); supporting `event_type` / `metric_code` matching 1:N metric definitions enables multiple filtered billable metrics over the same incoming event stream!)

### Performance Implications of Dynamic Filters
- Evaluating dynamic filters via ad-hoc SQL `JSONB` queries across 1,000,000+ raw `usage_events` at billing time would trigger sequential scans or bloated GIN index overhead and violate QA3 (`10,000 customers <= 10 min`).
- **Solution — Materialize at Async Aggregation Time**:
  1. Ingestion writes raw `properties` (`JSONB`) without a heavy GIN index on the hot write table.
  2. Async worker loads active `MetricDefinition` + `MetricFilter` definitions from an in-memory/Redis-cached registry (invalidated on metric config updates).
  3. Filters are evaluated in-process (`O(F)` microseconds per event) during async aggregation, incrementally updating `usage_aggregations`.
  4. Billing runs read pre-aggregated `usage_aggregations` by `(customer_id, subscription_id, period_start)` in O(1) indexed lookups!
- **Exact `UNIQUE_COUNT` Strategy**:
  - Rather than approximate sketches (HyperLogLog) which risk violating QA1 paisa-level accuracy, `usage_aggregation_distinct_values` stores `(aggregation_id, distinct_key_hash)` with `UNIQUE(aggregation_id, distinct_key_hash)` using `INSERT ... ON CONFLICT DO NOTHING`, guaranteeing exact deduplicated counts even across worker retries and out-of-order arrivals.
- **Out-of-Order `LATEST_VALUE` Strategy**:
  - `usage_aggregations` stores `latest_event_timestamp` and `latest_event_id`. Updates apply conditionally (`WHERE event_timestamp > latest_event_timestamp OR (event_timestamp = latest_event_timestamp AND event_id > latest_event_id)`), preventing delayed older events from overwriting fresher state.

---

## FR3 — Pricing Engine

### Specification Summary
- Supported charge types:
  1. `FLAT_FEE`
  2. `PER_UNIT`
  3. `GRADUATED_TIER`
  4. `VOLUME_TIER`
  5. `PACKAGE` (packages per N units, e.g., per 1,000 units, rounded up to whole packages)
  6. `PER_SEAT`
- Cross-cutting modifiers: `FreeAllowance` and `MinimumCommitment`.
- Currencies: `BDT` and `USD`; strictly **one currency per subscription** (and per `PricingPlan` / `CustomerBillingProfile` alignment).
- Extensibility: An instructor-provided new charge type must be pluggable **without modifying existing calculator classes**.

### Design Summary
- **Strategy Pattern (`ChargeCalculator`)**: Each charge type is an isolated Spring bean implementing `ChargeCalculator` (`supports(String chargeType)`, `calculate(ChargeContext)`).
- **Template Method (`AbstractChargeCalculator`)**: Centralizes currency verification, free allowance deduction (`billableQty = max(0, rawQty - freeAllowance)`), `DECIMAL128` intermediate math, single `HALF_EVEN` rounding at line finalization, and standardized `ChargeResult` construction.
- **Registry (`ChargeCalculatorRegistry`)**: Automatically collects `List<ChargeCalculator>` via Spring dependency injection and indexes them by `chargeType` string key (fail-fast startup check if duplicate keys exist).
- **Composite Pattern (`PricingComponent` / `PlanChargeGroup`)**: Composes multiple charges, allowances, and plan-level `MinimumCommitment` top-ups into a uniform evaluation tree (`PricingEngine.evaluate(PricingContext)`).
- **Open/Closed Extension**: Adding a new charge type (e.g., `PEAK_SURCHARGE` or `CAPPED_PER_UNIT`) requires ONLY adding one new class implementing `ChargeCalculator` annotated with `@Component` and configuring a `ChargeDefinition` row referencing its `charge_type` key + `config_json` parameters. Zero existing calculators or switch statements are edited.
- Detailed UML and interface contracts are documented in [Component Diagrams](../architecture/component-diagrams.md) and [Pattern Justification](../patterns/pattern-justification.md).

---

## FR4 — Subscription Management

### Specification Summary
- Operations: Create, Upgrade, Downgrade, Immediate changes, End-of-period changes, Proration, Pause, Resume, Cancel, Trial conversion, Trial expiration.
- Historical subscription changes must be preserved audibly.

### Lifecycle & State Transitions
- States: `TRIALING`, `ACTIVE`, `PAUSED`, `PAST_DUE`, `SUSPENDED`, `CANCELLED`, `EXPIRED`.
- **Valid transitions**:
  - `(new) -> TRIALING` (when trial configured) or `ACTIVE` (no trial).
  - `TRIALING -> ACTIVE` (trial conversion — manual or auto-convert at `trial_ends_at`), `TRIALING -> EXPIRED` (trial ends without conversion), `TRIALING -> CANCELLED` (explicit cancel during trial).
  - `ACTIVE -> PAUSED` (customer/admin pause; halts recurring flat/seat accrual or freezes period per pause policy), `ACTIVE -> PAST_DUE` (invoice unpaid past due date / dunning start), `ACTIVE -> CANCELLED` (immediate or scheduled at period end).
  - `PAUSED -> ACTIVE` (resume), `PAUSED -> CANCELLED`.
  - `PAST_DUE -> ACTIVE` (full payment recovery), `PAST_DUE -> SUSPENDED` (dunning Day 7 exhausted), `PAST_DUE -> CANCELLED`.
  - `SUSPENDED -> ACTIVE` (payment recovery + reactivation), `SUSPENDED -> CANCELLED`.
  - Terminal states: `CANCELLED`, `EXPIRED` (no transitions out; re-subscribing creates a new `Subscription`).
- **Immediate vs End-of-Period Changes**:
  - **Immediate Upgrade/Downgrade**: Ends old `SubscriptionItem` / plan assignment at `effective_at`, computes proration credit for unused remainder of old flat/seat charges and prorated charge for remaining fraction of new plan (`SubscriptionChange` persisted immediately), shifts `pricing_plan_version_id`, and records `SubscriptionHistory`. Usage counters for current period either carry over or split cleanly per item effective window (`active_from..active_to`).
  - **End-of-Period Change**: Creates `SubscriptionChange (status = PENDING, timing = END_OF_PERIOD, effective_at = current_period_end)`. Applied atomically by a period-rollover step before the new period opens.
- **Historical Preservation**:
  - `subscription_history` is append-only (captures `from_status`, `to_status`, `from_plan_version_id`, `to_plan_version_id`, actor, timestamp, and `snapshot_json`).
  - `subscription_periods` permanently retains which `pricing_plan_version_id` governed each past period.

---

## FR5 — Billing Run

### Specification Summary
- Executed via **Spring Batch** with chunk processing, customer-based partitioning, restartability, draft invoices, invoice finalization, tax calculation, credit application, and full line-item traceability.
- Restarting a crashed or partially failed run must **never** create duplicate invoices.

### Safe Execution & Transaction Strategy
1. **Step 1 (`PrepareBillingRunTasklet`)**: Creates/resumes `BillingRun`, locks deterministic `cutoff_timestamp`, snapshots eligible closed `(customer_id, subscription_id, billing_period_id)` rows into `billing_run_customers` with `partition_id = hash(customer_id) % gridSize` (`status = PENDING`). Idempotent via `UNIQUE (billing_run_id, subscription_id, billing_period_id)`.
2. **Step 2 (`PartitionedInvoiceGenerationStep`)**: `CustomerRangePartitioner` spawns `gridSize` worker steps (bounded thread pool). Each worker reads chunks of `PENDING`/`FAILED` `billing_run_customers` rows.
3. **Per-Chunk Transaction Boundary**:
   - Inside one Spring Batch chunk transaction:
     1. Compute draft `Invoice` + `InvoiceLine`s + `InvoiceLineEventReference`s + pending `UsageAdjustment`s + `SubscriptionChange` prorations + `TaxRule` application.
     2. Enforce idempotency via `UNIQUE (subscription_id, billing_period_id)` for `PERIODIC` invoices (`status IN ('DRAFT', 'FINALIZED')`).
     3. Apply available `CreditAccount` balance via `payments.CreditApplicationService` with idempotency key `INVOICE_CREDIT:<invoice_id>` (`UNIQUE (reference_type, reference_id, transaction_type)`).
     4. Transition invoice `DRAFT -> FINALIZED` (or keep `DRAFT` if run is executed in `DRY_RUN / DRAFT_PREVIEW` mode, followed by explicit finalization!). Supporting a `DRAFT` execution mode and a `FINALIZE` transition satisfies both "Draft invoices" and "Invoice finalization" cleanly!
     5. Write `InvoiceFinalizedEvent` to `outbox_events` / Spring Modulith `event_publication`.
     6. Update `billing_run_customers.status = SUCCEEDED`, `invoice_id = ...`.
   - **Failure isolation**: If one customer throws an exception, Spring Batch fault tolerance rolls back the chunk, switches to item-by-item retry/skip, marks only the broken customer `FAILED` in `billing_run_customers`, and finishes all healthy customers.
   - **Crash recovery**: Restarting the `JobExecution` skips `SUCCEEDED` rows and cannot insert duplicate invoices due to database unique constraints.

---

## FR6 — Credits and Corrections

### Specification Summary
- Support prepaid balances, credit transactions, credit notes, dispute corrections, and late usage adjustments.
- Must provide an auditable credit ledger.

### Auditable Credit Ledger Design
- **`CreditAccount`**: One per `(customer_id, currency)` holding cached `balance_amount` guarded by `@Version` optimistic locking and database check `balance_amount >= 0` (preventing unauthorized negative balances).
- **`CreditTransaction`**: Immutable append-only ledger (`PREPAID_TOPUP`, `INVOICE_APPLICATION`, `CREDIT_NOTE_GRANT`, `DISPUTE_CREDIT`, `EXPIRATION`, `REVERSAL`). Every row records signed/typed `amount`, resulting `balance_after`, `reference_type`, `reference_id`, and `idempotency_key`. Reconcilable at any moment via `SUM(signed_amounts) == credit_accounts.balance_amount`.
- **`CreditNote`**: Immutable credit document issued against a `FINALIZED` invoice (for overbilling, disputes, or goodwill refunds). Never alters the original invoice; instead creates a `CreditNote` + `CreditNoteIssuedEvent` that credits the customer's `CreditAccount` via a `CREDIT_NOTE_GRANT` transaction.
- **`InvoiceAdjustment` & `UsageAdjustment`**: Represent post-finalization debits/credits and 72-hour late usage deltas, billed transparently on the next invoice without mutating finalized history.

---

## FR7 — Live Spend

### Specification Summary
- Provide customers with current usage, estimated charges, configurable budgets, and 50% / 80% / 100% threshold alerts.
- Estimates must refresh within **1 minute** of usage ingestion while PostgreSQL remains the financial source of truth.

### Architecture Summary
- As `OutboxDispatcher` updates `usage_aggregations` in PostgreSQL, it emits `UsageAggregatedEvent`.
- `LiveSpendEstimator` (in `invoicing`) recomputes the customer's current-period estimate using the **exact same stateless `PricingEngine`** (`catalogue`) + current `Subscription` + `TaxRule`, and writes the computed snapshot (`LiveSpendSnapshot`) into **Redis** under key `meterflow:live-spend:{customerId}:{subscriptionId}:{periodId}` with `TTL = 120s` (or `5m`, refreshed on every aggregation batch and background sweep fallback every 30–60s so even quiet/stale periods stay fresh within 1 minute).
- On `GET /api/v1/customers/{customerId}/live-spend`: Redis hit returns in `< 5 ms`; Redis miss computes directly from PostgreSQL `usage_aggregations` + `subscriptions` + `pricing_plan_versions` and repopulates Redis.
- **Budget threshold tracking**: Evaluated against `customer_budgets` during live spend refresh. Deduplicated in PostgreSQL table `budget_threshold_alerts` with `UNIQUE (customer_budget_id, billing_period_id, threshold_pct)` so Redis evictions can **never** cause duplicate 50%/80%/100% alerts or missed alerts.

---

## FR8 — Dunning

### Specification Summary
- Mock payment provider integration.
- Retry schedule: **Day 1**, **Day 3**, **Day 7** after initial payment failure.
- Account lifecycle: `ACTIVE -> PAST_DUE -> SUSPENDED`; successful payment allows appropriate reactivation.

### Persistent Retry & Lifecycle Design
- On `InvoiceFinalizedEvent` (when `amount_due > 0`), `payments` creates a `Payment (PENDING)` and executes Attempt #1 via `PaymentProviderGateway` (`MockPaymentProvider`).
- If Attempt #1 fails:
  1. `DunningRecord` is created (`state = PAST_DUE`, `current_step = 0`), emitting `DunningStateChangedEvent` -> `subscription` transitions `ACTIVE -> PAST_DUE`.
  2. Persistent `PaymentRetry` rows are scheduled for `failed_at + 1 day`, `failed_at + 3 days`, and `failed_at + 7 days` (`status = SCHEDULED`).
  3. A Spring `@Scheduled` dunning poller (claiming due rows with `SELECT ... FOR UPDATE SKIP LOCKED` where `scheduled_at <= NOW()` and `status = SCHEDULED`) executes each retry, persisting a `PaymentAttempt`.
  4. If retry succeeds at Day 1, Day 3, or Day 7 (or customer pays manually via portal): remaining `SCHEDULED` retries are cancelled, `DunningRecord -> RECOVERED`, `Payment -> SUCCEEDED`, and `PaymentSucceededEvent` reactivates `Subscription` (`PAST_DUE` or `SUSPENDED` -> `ACTIVE`).
  5. If Day 7 retry fails: `DunningRecord -> SUSPENDED`, emitting `AccountSuspensionRequestedEvent` -> `subscription` transitions `PAST_DUE -> SUSPENDED` and `customer.status -> SUSPENDED`.

---

## FR9 — Webhooks

### Specification Summary
- Required event types: `invoice.finalised`, `payment.failed`, `usage.threshold_reached`.
- Requirements: HMAC-SHA256 payload signatures, exponential backoff retries, persistent delivery logs, manual replay, and full attempt history.

### Reliable Delivery Architecture
- Domain events (`InvoiceFinalizedEvent`, `PaymentFailedEvent`, `UsageThresholdReachedEvent`) trigger `WebhookIngestionListener` (`webhook` module), creating one immutable `WebhookEvent` (`UNIQUE (source_event_id, event_type)`) and one `WebhookDelivery` per matching active `WebhookEndpoint` (`UNIQUE (webhook_event_id, webhook_endpoint_id)`).
- `WebhookDeliveryWorker` signs each payload using **`HMAC-SHA256`** over `<timestamp>.<rawJsonPayload>` (`X-MeterFlow-Signature: t=<epoch>,v1=<hex_hmac>`), enabling replay-window validation on the customer receiver side.
- HTTP `2xx` marks `WebhookDelivery -> SUCCEEDED`. Non-2xx, 429, or network timeouts record a `WebhookAttempt`, compute exponential backoff with jitter (e.g., `1m, 5m, 15m, 1h, 6h`, max 5 automatic attempts), and transition to `DEAD_LETTER` after exhaustion.
- Manual replay (`POST /api/v1/webhooks/deliveries/{deliveryId}/replay`) appends a new `WebhookAttempt (trigger_type = MANUAL_REPLAY)` onto the existing `WebhookDelivery` without creating duplicate delivery records.

---

## FR10 — Plan Versions

### Specification Summary
- Pricing plan edits produce new immutable versions.
- Active subscriptions stay pinned to their assigned `PricingPlanVersion` until explicitly migrated.
- Support version history, migration, historical simulation, and price comparison.

### Versioning, Migration & Simulation Design
- **`PricingPlan`** acts as the logical catalog product; **`PricingPlanVersion`** holds the immutable pricing graph (`version_number`, `status = DRAFT | PUBLISHED | DEPRECATED`). Once `PUBLISHED`, updates to its `ChargeDefinition`s, `PricingTier`s, `FreeAllowance`s, or `MinimumCommitment`s are rejected by domain invariants (HTTP `409 Conflict`).
- **Migration**: `Subscription` references an exact `pricing_plan_version_id`. Admin/operator migration creates a `SubscriptionChange (PLAN_MIGRATION)` either `IMMEDIATE` (with proration) or `END_OF_PERIOD` (no proration).
- **Historical Simulation & Price Comparison (`simulation` module)**:
  - Loads a customer's actual historical `UsageAggregation` snapshot from a past `BillingPeriod` and evaluates it side-by-side through `PricingEngine` against both `currentPlanVersion` and `candidatePlanVersion` in read-only memory (`dry-run` mode — zero database mutations).
  - Returns line-by-line delta, total difference, percentage impact, and currency-validated comparison.
