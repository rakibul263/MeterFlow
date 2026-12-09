# Performance & Quality Verification Strategy

This document defines the exact Phase 13 verification harnesses, workload models, failure injections, and pass/fail criteria for `QA1`–`QA5`.

> **Phase 0 Statement**: Zero performance benchmarks have been run yet. All targets below are **verification test specifications** to be executed and documented in Phase 13's Quality Evidence Report (`C9`).

---

## 1. QA1 — One-Million-Event Accuracy & Reconciliation Test

### Objective
Prove zero duplicate billing, correct late-event adjustment handling, and `0.00` paisa/cent variance against an independent reference calculator at 1M-event scale.

### Test Harness & Dataset Design
1. **Deterministic Seeded Generator** (`scripts/generate-qa1-dataset` or Java verification runner):
   - **Total volume**: `1,000,000` raw submitted events across `500–1,000` customers (`BDT` and `USD` mix), covering all 5 metric aggregations (`SUM`, `COUNT`, `MAXIMUM`, `UNIQUE_COUNT`, `LATEST_VALUE`), dynamic filters (`region`, `api_endpoint`, custom `properties`), all 6 charge types, free allowances, minimum commitments, proration changes, and prepaid credits.
   - **Injected Duplicates (`3%` = `30,000` events)**: Same `(customer_id, idempotency_key)` and identical payload re-sent both sequentially and in concurrent batches (plus small subset of `IDEMPOTENCY_CONFLICT` mutated payloads verified as rejected).
   - **Injected Late Arrivals (`2%` = `20,000` events)**:
     - `15,000` events timestamped in closed Period `P1` arriving **within `72 hours`** (`received_at <= P1.end + 72h`) -> must generate `UsageAdjustment`s billed on Period `P2` invoice.
     - `5,000` events timestamped in closed Period `P1` arriving **beyond `72 hours`** (`received_at > P1.end + 72h`) -> must mark `EXPIRED_BEYOND_GRACE` and contribute `0.00` to invoices.
2. **Independent Reference Calculator**:
   - Standalone verification engine (written completely independently of `com.meterflow.catalogue` and `com.meterflow.invoicing` classes) reads raw input events and plan/tax tables directly.
3. **Pass/Fail Criteria**:
   - Event accounting conservation holds identically (`Unique Accepted == OnTime + Late<=72h + Expired>72h`).
   - `0` duplicate periodic invoices; `0` double-billed duplicate events.
   - **100% of generated Period 1 & Period 2 invoices** match independent reference totals to **`0.00` BDT / USD** (0 paisa/cent delta).

---

## 2. QA2 — 2,000 Events/Second Ingestion Load Test (k6)

### Objective
Validate sustained `2,000 EPS` ingestion at `p95 <= 100 ms` API acknowledgement latency inside the 8 GB RAM Docker Compose container envelope, while measuring downstream async processing latency independently.

### k6 Workload Model
- **Environment**: Docker Compose stack running with production-like limits (`meterflow-app: 2 GB`, `postgres: 1 GB`, `redis: 256 MB`).
- **Pre-warm**: `1,000` active customers + `10` metric definitions cached.
- **Scenarios Executed**:
  1. **Primary Steady-State (`batchSize = 100`)**: `constant-arrival-rate` at **`20 req/s`** (`= 2,000 events/sec`), `preAllocatedVUs = 40`, `maxVUs = 100`, duration **`5 minutes`** (600,000 events).
  2. **Large-Batch Stress (`batchSize = 1,000`)**: `constant-arrival-rate` at **`2–4 req/s`** (`= 2,000–4,000 events/sec`), duration **`3 minutes`** (validates max-envelope request handling & memory stability).
  3. **Small-Batch Concurrency Stress (`batchSize = 50`)**: `40 req/s` (`= 2,000 events/sec`), duration **`3 minutes`** (stresses HTTP threads + DB transaction commit rate).
  4. **Contention Run**: Execute `2,000 EPS` (or defined baseline ingestion) **simultaneously with an active Spring Batch billing run** to confirm ingestion isolation (FR1).
- **Separate Measurements Collected**:
  - **API Acknowledgement Latency**: k6 `http_req_duration` (`p50`, `p95`, `p99`) + HTTP error rate (`0%` `5xx`).
  - **Downstream Processing Lag**: Micrometer `meterflow.outbox.processing.lag` (`processed_at - received_at`) and `outbox.backlog.count` draining cleanly after test stop.
- **Pass/Fail Criteria**:
  - Sustained throughput `>= 2,000 events/s` with `0%` unexpected `5xx` errors.
  - API acknowledgement **`p95 <= 100 ms`**.
  - Outbox worker drains backlog with `0` lost/stuck events (`DEAD_LETTER == 0`) and lag `< 60 s` (FR7 preservation).

---

## 3. QA3 — 10,000-Customer Partitioned Billing Run & Crash-Restart Test

### Objective
Verify full billing generation for `10,000` customers completes in `<= 10 minutes` and recovers cleanly from mid-run process termination with zero duplicate invoices.

### Test Configuration & Scenario
- **Dataset**: `10,000` active customers (`7,000` BDT, `3,000` USD) spanning mixed plan complexity (`FLAT + PER_UNIT`, `GRADUATED_TIER + FREE_ALLOWANCE`, `VOLUME_TIER + MIN_COMMITMENT`, `PACKAGE + PER_SEAT`, plus `1,000` with prepaid credit balances and `500` with mid-period prorated plan changes or late adjustments). Pre-aggregated `usage_aggregations` populated across 3–5 metrics per customer.
- **Tuning Sweep**: Measure `(partitions=8, workers=4, chunk=50)`, `(partitions=8, workers=6, chunk=50)`, and `(partitions=8, workers=6, chunk=100)`.
- **Failure Injection & Restart Test**:
  1. Launch `10,000`-customer run #1 -> inject abrupt container `SIGKILL` when ~`4,500–5,500` invoices have committed.
  2. Restart `meterflow-app` and execute `POST /api/v1/billing-runs/{id}/restart`.
  3. Also inject 10 intentionally invalid customer tax profiles in a dedicated run to verify `FaultTolerantStep` per-customer skip isolation (`9,990` `SUCCEEDED`, `10` `FAILED`).
- **Pass/Fail Criteria**:
  - Clean run completion time **`<= 600 seconds` (`<= 10 min`)**.
  - Crash-restart run finishes all remaining customers with **`COUNT(invoices) == 10,000`** and **`0` duplicates** (`0` double credit deductions).
  - JVM container stays under `2 GB` limit with zero `OutOfMemoryError`.

---

## 4. QA4 — Pricing Agility & Open/Closed Extension Test

### Objective
Prove both configuration-only plan agility and zero-modification code extensibility.

### Verification Tests
1. **Configuration-Only Test**: Via REST API, create new metric filter (`region = "us-east-1"`), compose new `PricingPlanVersion` with modified tiers, free allowance, and minimum commitment, publish it, and execute billing without restarting or editing Java code.
2. **New Charge Type Extension Test**: Add a synthetic test calculator (e.g., `STEPPED_BAND_SURCHARGE` `@Component implements ChargeCalculator`) inside a test package, configure a plan version JSON referencing `"STEPPED_BAND_SURCHARGE"`, run `PricingEngine` + invoice generation, and assert:
   - Accurate financial output.
   - `git diff` confirms **zero changes** to `PricingEngine` or any of the 6 existing `ChargeCalculator` classes.

---

## 5. QA5 — Transparency, Single-Call Explain & Estimate Parity Test

### Objective
Verify single-call invoice explanation completeness and `<= 1%` live-estimate-to-invoice accuracy.

### Verification Tests
1. **1-Call Explanation Verification**: Invoke `GET /api/v1/invoices/{id}/explain` once; assert response includes raw quantity, free allowance deducted, tier-by-tier rates/amounts, minimum commitment check, proration details, tax calculation formula, credit applied, and `usage_aggregation_id` + `eventCount` + timestamp bounds.
2. **Estimate Parity Verification**: Across 100 diverse customers:
   - Ingest usage -> wait `<= 60 s` -> capture `GET /api/v1/customers/{id}/live-spend` -> immediately close period with zero further events -> execute billing run -> compare `liveSpend.estimatedTotal` vs `finalInvoice.grossTotalAmount`.
   - **Pass Criteria**: Relative difference `<= 1.0%` for 100% of customers (expected exact `0.00%` parity under frozen event sets).
