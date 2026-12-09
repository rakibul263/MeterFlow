# Quality Attributes Analysis (QA1–QA5)

This document defines the architectural mechanisms, engineering invariants, and measurement methodologies required to achieve MeterFlow's quantitative quality attribute targets.

> **Important Note on Phase 0 Scope**: No benchmarks have been executed in Phase 0. All runtime metrics listed here are **target specifications** and **architectural design envelopes** to be empirically validated in Phase 13.

---

## QA1 — Financial & Event Accounting Accuracy

### Target Specification
- Volume benchmark: **1,000,000 usage events** containing **3% injected duplicates** (30,000) and **2% late arrivals** (20,000 across within-grace and post-grace boundaries).
- **Zero duplicate billing**.
- **Independent recomputation match** (0 discrepancies).
- **Financial accuracy to the last paisa / cent** (`0.01 BDT` / `0.01 USD`).

### Architectural & Engineering Mechanisms

1. **Idempotency Strategy**
   - Natural business deduplication key `(customer_id, idempotency_key)` enforced at the database layer (`UNIQUE` constraint on `usage_events`), eliminating application-level race windows.
   - Canonical SHA-256 `payload_hash` check distinguishes benign retries (`DUPLICATE_IGNORED`) from key misuse (`IDEMPOTENCY_CONFLICT`).
   - Exact deduplication extends downstream: `usage_aggregation_distinct_values` prevents double-counting `UNIQUE_COUNT`, `invoices` uniqueness prevents duplicate period invoices, and `credit_transactions` uniqueness prevents duplicate credit applications.

2. **Decimal Precision & `Money` Value Object**
   - Binary floating-point (`double`, `float`) is forbidden across all financial, quantity, and tax domains.
   - `Money` encapsulates immutable `BigDecimal amount` + `Currency` (`BDT`, `USD`), enforcing currency equality before arithmetic (`CurrencyMismatchException` on cross-currency operations).
   - Storage precisions: monetary ledger/invoice totals `NUMERIC(19,4)`, unit prices `NUMERIC(19,6)`, quantities `NUMERIC(24,6)`, tax rates `NUMERIC(7,4)`.

3. **Rounding Policy & Avoiding Cumulative Rounding Errors**
   - **Intermediate precision**: All intermediate math (tier slicing, package division, proration fractions `remainingSeconds / totalPeriodSeconds`, tax multiplication) uses `MathContext.DECIMAL128` (34 significant digits) with **no intermediate rounding**.
   - **Single-point rounding**: Results are rounded **once** at the financial line / total boundary to the currency's minor unit (`2` decimal places for both BDT and USD) using **`RoundingMode.HALF_EVEN`** (Banker's Rounding), preventing upward bias over large event volumes.
   - **Tax consistency**: Tax is computed once on the sum of taxable invoice lines (`taxableSubtotal * taxRate / 100`) and rounded once to scale `2`, ensuring `grossTotal = subtotal + taxAmount` holds without multi-line rounding drift.

4. **Event Accounting Conservation Invariant**
   - Across any 1,000,000-event test dataset, an accounting conservation equation must hold strictly:
     $$\text{Unique Valid Accepted Events} = \text{On-Time Billed Events} + \text{Late Adjustments (}\le 72\text{h)} + \text{Expired Beyond Grace (}>72\text{h)} + \text{Open Period Unbilled Events}$$
   - And `Ingested Requests == Accepted Unique + Duplicates Ignored + Validation/Conflict Rejects`.

5. **Independent Reference Calculator**
   - To eliminate shared-bug blind spots, QA1 verification builds a completely independent reference verifier (e.g., standalone SQL/Python/Java verifier outside `com.meterflow.catalogue.domain`) that reads raw `usage_events`, `metric_definitions`, `pricing_plan_versions`, `subscription_changes`, `credit_transactions`, and `tax_rules` from PostgreSQL and computes expected invoice totals independently.
   - Test passes only if every generated invoice matches the reference calculator to **exact `0.00` delta** (0 paisa/cent variance).

6. **Auditability**
   - Every `InvoiceLine` persists `calculation_breakdown` JSONB + `InvoiceLineEventReference` linking to `usage_aggregations` and `usage_adjustments`, allowing full mathematical audit from raw event IDs to finalized invoice total.

---

## QA2 — Event Ingestion Performance

### Target Specification
- Sustained ingestion throughput: **2,000 events/second**.
- API latency: **`p95 <= 100 ms`**.

### Critical Clarification: Two Distinct Latency Metrics
MeterFlow explicitly separates ingestion latency into two independently measured metrics:

| Metric | Definition | Target | Measurement Point |
|---|---|---|---|
| **API Acknowledgement Latency** | Time from HTTP `POST /api/v1/usage-events/batch` arrival until PostgreSQL commits `usage_events` + `outbox_events` and returns `202`/`207`. | **`p95 <= 100 ms`** at `>= 2,000 events/sec` | k6 `http_req_duration` + Micrometer `http.server.requests` |
| **Downstream Processing Latency (Aggregation Lag)** | Time from `usage_events.received_at` until async `OutboxDispatcher` updates `usage_aggregations` and Redis live spend. | **`p95 <= 5 s`**, **`p99 <= 15 s`** (hard upper bound `< 60 s` for FR7) | Micrometer timer `meterflow.outbox.processing.lag` (`processed_at - received_at`) |

Treating these separately prevents conflating synchronous HTTP responsiveness with asynchronous pipeline throughput while still enforcing strict backpressure boundaries so outbox queues do not grow unboundedly.

### Engineering Mechanisms

1. **Batch Inserts & JDBC Tuning**
   - Up to 1,000 events per HTTP request map to a single multi-row SQL `INSERT INTO usage_events (...) VALUES ... ON CONFLICT (customer_id, idempotency_key) DO NOTHING RETURNING ...` via Spring `JdbcTemplate` / PostgreSQL prepared batching (bypassing Hibernate entity state tracking overhead on the hot ingestion path!).
   - Avoiding JPA `EntityManager.persist()` loop for 1,000 events per request eliminates Hibernate dirty-checking, entity lifecycle allocations, and N+1 round trips.
   - Instead of 1,000 separate `outbox_events` rows per batch, ingestion writes **compact chunked `outbox_events` envelopes** (e.g., 1 outbox row per batch or per `(customer_id, batch_chunk)` of up to 100 event IDs) — cutting outbox write amplification by 10x–100x while keeping transaction size minimal!

2. **Database Indexing Discipline on Write-Heavy Table**
   - Keep indexes on `usage_events` minimal and purposeful:
     1. Primary Key (`id`, UUIDv7 — sequential insert ordering drastically reduces B-tree page splits compared to random UUIDv4!).
     2. `UNIQUE (customer_id, idempotency_key)` (required for idempotency).
     3. Composite `(customer_id, metric_code, event_timestamp)` or partial index `WHERE processing_status = 'PENDING'` for worker/traceability reads.
   - No GIN index on `usage_events.properties` (filters are evaluated in-memory by async workers).

3. **Connection Pooling & Transaction Size**
   - HikariCP `maximum-pool-size = 30` (leaving headroom within PostgreSQL `max_connections = 100` for batch workers and admin tools).
   - Ingestion transactions perform only: (a) read cached customer/metric existence (L1/Redis hit -> 0 DB reads on steady state), (b) 1 batched `INSERT` into `usage_events`, (c) 1 batched `INSERT` into `outbox_events`. Transaction duration stays in the single-digit millisecond range.

4. **Queue Management & Backpressure**
   - `OutboxDispatcher` polls with `FOR UPDATE SKIP LOCKED LIMIT 250` across a bounded worker pool (`4` virtual/platform workers during steady load, tunable).
   - If outbox lag exceeds threshold (e.g., `> 50,000` pending events), Micrometer alerts fire (`outbox.backlog.depth`). Memory stays bounded because the queue lives on PostgreSQL disk, not unbounded in-JVM `BlockingQueue`s (critical for the 8 GB RAM constraint).

5. **Load-Testing Methodology**
   - Executed via **k6** against containerized Spring Boot + PostgreSQL + Redis under the 8 GB laptop Docker Compose memory limits (`2 GB` app, `1 GB` PostgreSQL, `256 MB` Redis), measuring both `batchSize = 100` (20 req/s = 2,000 EPS) and `batchSize = 500` / `1,000` sustained over 5–10 minutes with simultaneous read/billing load.

---

## QA3 — Billing Batch Performance

### Target Specification
- Generate accurate, traceable, finalized invoices for **10,000 customers in 10 minutes or less** (`<= 600 s`, requiring `>= 16.7 customers/sec`; design target `>= 30 customers/sec` for safety margin).

### Engineering Mechanisms

1. **Spring Batch Partitioned Architecture**
   - `CustomerRangePartitioner` divides pre-staged `billing_run_customers` across `gridSize = 8` partitions executed concurrently by a bounded `TaskExecutor` (tunable starting configuration: **4–8 worker threads**).
   - **Why pre-aggregated reads matter**: Each worker evaluates a customer's invoice using pre-computed `usage_aggregations` + `pricing_plan_versions` + `subscriptions`, NOT scanning raw `usage_events`! That turns a multi-million-row scan into ~1–10 indexed row lookups per customer.

2. **Chunk Size vs Connection Pool & Memory Balance**
   - Initial tunable starting assumptions (not claimed proven): **`chunkSize = 50`**, **`partitions = 8`**, **`workerThreads = 6`**, **`HikariCP max = 30`**.
   - With 6 concurrent workers, each worker holds at most 1 DB transaction/connection during a chunk write (~6 connections total), leaving 24 connections available for concurrent API usage ingestion and portal reads!
   - With `chunkSize = 50`, uncommitted heap state stays tiny (`< 50 MB` across all threads), protecting the 2 GB JVM heap on an 8 GB laptop.

3. **Job Restartability, Idempotency & Failure Recovery**
   - Spring Batch metadata (`BATCH_*` tables in PostgreSQL) persists `JobExecution` and `StepExecution` chunk checkpoints.
   - Combined with `billing_run_customers.status` (`PENDING | SUCCEEDED | FAILED`) and `UNIQUE (subscription_id, billing_period_id)` on `invoices`, killing the JVM mid-run (e.g., at customer 5,000) and restarting resumes only incomplete chunks/partitions without re-invoicing customers 1–5,000.
   - Single-customer anomalies (e.g., corrupted tax code) are isolated via `FaultTolerantStep` skip policy (`billing_run_customers.status = FAILED`), preventing a single bad record from aborting the 10,000-customer batch.

---

## QA4 — Pricing Agility

### Target Specification
- Modify pricing plans via configuration without changing aggregation or pricing code.
- Introduce a **new instructor-provided charge type** during checkpoint evaluation **without modifying any existing `ChargeCalculator` implementation or `PricingEngine` core loop**.

### Engineering Mechanisms
1. **Configuration-Driven Plan Versioning**: `PricingPlanVersion`, `ChargeDefinition`, `ChargeConfiguration`, `PricingTier`, `FreeAllowance`, and `MinimumCommitment` are stored relationally + JSONB in PostgreSQL; business administrators compose and publish new plans via API/UI.
2. **SPI & Auto-Registration**: `ChargeCalculator` interface + Spring `List<ChargeCalculator>` injection into `ChargeCalculatorRegistry` (`Map<String, ChargeCalculator>`).
3. **Open/Closed Verification**:
   - Planned automated test (`PricingExtensionIntegrationTest`): registers a synthetic new calculator `@Component` in a test package (e.g., `TIERED_SURCHARGE` or `MINIMUM_STEP_FEE`), configures a `PricingPlanVersion` referencing its string key via JSON configuration, runs `PricingEngine`, and verifies correct invoice output with **zero git diff** to existing calculators or `PricingEngine`.

---

## QA5 — Billing Transparency & Estimate Parity

### Target Specification
- **One API call** to explain every calculation step on an invoice line (`GET /api/v1/invoices/{invoiceId}/explain`).
- **Live estimate within 1%** of the final invoice for equivalent usage events (`|liveEstimate - finalInvoice| / finalInvoice <= 0.01`; architectural goal is **exact `0%` match** for equivalent closed-snapshot inputs!).

### Engineering Mechanisms
1. **Single-Call Explanation Payload**:
   - `invoice_lines.calculation_breakdown` (`JSONB`) stores the exact snapshot emitted by `PricingExplanationVisitor`: `pricingPlanVersionId`, `chargeType`, `rawQuantity`, `freeAllowanceDeducted`, `billableQuantity`, tier-by-tier unit/price/amount lines, minimum commitment top-up logic, proration fraction `(remainingSeconds / periodSeconds)`, and `taxRateApplied`.
   - `invoice_line_event_references` connects each line to `usage_aggregation_id`, `event_count`, `first_event_timestamp`, and `last_event_timestamp` — retrieved via a single indexed join in `GET /api/v1/invoices/{id}/explain`.
2. **Estimate / Final Calculation Parity**:
   - `LiveSpendEstimator` invokes the **identical pure-function `PricingEngine` and `TaxCalculator`** in `catalogue` used by the Spring Batch `InvoiceGenerationProcessor`, passing read-only `UsageAggregation` snapshots without mutating `Invoice` or `CreditTransaction` state.
   - Because both use identical `BigDecimal` `DECIMAL128` + `HALF_EVEN` logic and identical `PricingPlanVersion`, live spend and final invoice diverge only if un-ingested/late events arrive after the estimate or mid-period subscription changes occur after the cached snapshot — guaranteed `0%` variance for equivalent event sets, far exceeding the `<= 1%` requirement.
