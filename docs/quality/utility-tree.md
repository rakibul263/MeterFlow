# Quality Attribute Utility Tree

This utility tree translates MeterFlow's system quality goals (`QA1`–`QA5`, `FR7`–`FR9`, security) into concrete, measurable **Architecture Scenarios** (Source, Stimulus, Environment, Response, Response Measure, Priority) for evaluation in the Mini-ATAM.

---

## Hierarchical Utility Summary

```text
MeterFlow Quality Utility
├── Performance & Scalability
│   ├── Event Ingestion Throughput & Latency (QA2)         [High, High]
│   ├── Partitioned Billing Batch Completion (QA3)         [High, High]
│   └── Sub-Minute Live Spend Freshness (FR7 / QA5)        [Medium, High]
├── Financial Correctness & Resilience
│   ├── End-to-End 1M Event Billing Accuracy (QA1)         [High, High]
│   ├── Crash-Safe Billing Job Restartability (FR5 / QA3)  [High, High]
│   └── One-Call Traceability & Estimate Parity (QA5)      [Medium, High]
├── Modifiability & Extensibility
│   └── Zero-Edit Charge Calculator Extension (QA4 / C10)  [High, High]
├── Security & Data Isolation
│   └── Multi-Tenant Cross-Customer Isolation (C3 / Sec)   [High, High]
└── Integration Reliability
    └── Guaranteed Signed Webhook Delivery (FR9)           [Medium, Medium]
```

---

## Detailed Quality Scenarios

| Scenario ID | Quality Attribute | Source | Stimulus | Environment | Response | Response Measure | Priority `(Importance, Difficulty)` |
|---|---|---|---|---|---|---|---|
| **UT-01** | **Ingestion Performance (QA2)** | External usage-producing applications | Send sustained **2,000 usage events/sec** across concurrent batched HTTP POST requests (`<= 1,000` events/batch) | 8 GB RAM Docker Compose stack (`2 GB` app, `1 GB` PG, `256 MB` Redis) with active background workers | Ingestion persists `usage_events` + chunked `outbox_events` in one ACID transaction and returns `202`/`207` immediately; aggregation follows asynchronously | API Ack **`p95 <= 100 ms`** at `>= 2,000 EPS`; Async lag `p95 <= 5 s` (measured separately) | `(H, H)` |
| **UT-02** | **Billing Accuracy (QA1)** | Usage stream + scheduled billing run | Ingest **1,000,000 events** containing **3% duplicates** (30k) and **2% late arrivals** (<=72h & >72h), then run billing | Multi-currency (`BDT`, `USD`), tiered/volume/package/flat/seat plans, taxes, prepaid credits | Unique constraint discards duplicates, late events <=72h become `UsageAdjustment`s, `>72h` mark `EXPIRED_BEYOND_GRACE`, invoices finalize immutably | **`0` duplicate invoices/charges**; **`0.00` paisa/cent delta** vs independent reference calculator | `(H, H)` |
| **UT-03** | **Billing Performance & Restartability (QA3)** | Billing Operator / Scheduler | Trigger billing run for **10,000 customers**; simulate abrupt JVM crash (`SIGKILL`) at ~50% completion and restart | 8 GB RAM Docker Compose stack with concurrent moderate usage ingestion (`>= 500 EPS`) | Partitioned Spring Batch skips `SUCCEEDED` customers via `BATCH_*` + `billing_run_customers` and finishes remaining customers cleanly | Total active processing time **`<= 10 min (600 s)`**; **`0` duplicate finalized invoices** post-restart | `(H, H)` |
| **UT-04** | **Pricing Agility (QA4 / C10)** | Course Instructor / Product Owner | Introduce an unseen new charge type (e.g., stepped threshold fee) during checkpoint evaluation | Existing `catalogue` module codebase with 6 built-in calculators | Implement one new `ChargeCalculator` `@Component` and register plan config JSON | **`0` lines modified** in existing calculators or `PricingEngine`; new charge type passes integration invoice test | `(H, M)` |
| **UT-05** | **Invoice Traceability & Estimate Parity (QA5)** | Customer Portal / Auditor | Request explanation of finalized invoice (`GET /invoices/{id}/explain`) and compare against pre-close `live-spend` estimate | Finalized multi-line invoice with free allowance, graduated tiers, min commitment, and tax | Returns full pre-computed line math and event aggregation refs in single API call | **1 HTTP call** returns complete breakdown; live estimate within **`<= 1%`** (target `0%`) of final invoice for identical events | `(M, M)` |
| **UT-06** | **Live Spend Freshness (FR7)** | External app & Customer Portal | Customer sends burst of usage events pushing spend across 50%, 80%, and 100% of monthly budget | Redis `256 MB` (`allkeys-lru`) cache active alongside Postgres outbox | Async worker aggregates usage, refreshes Redis `live-spend` key, and emits single deduplicated alert per threshold via PG constraint | Live spend reflects usage within **`<= 60 s`**; portal reads `< 10 ms` on cache hit; **exact `1` alert per threshold** even after Redis flush | `(M, M)` |
| **UT-07** | **Security & Multi-Tenant Isolation** | Authenticated Customer B (malicious/buggy client) | Attempt IDOR read/mutation on Customer A's `/customers/{A}/live-spend`, `/invoices/{invA}`, or `/webhooks` | Spring Security RBAC + JWT/session active | `TenantAuthorizationGuard` & scoped repository reject access based on verified principal `customerId` | **100% blocked** (`403 Forbidden` or `404 Not Found`); **`0` cross-tenant bytes leaked**; audit event logged | `(H, M)` |
| **UT-08** | **Webhook Reliability (FR9)** | `InvoiceFinalized` / `PaymentFailed` / `UsageThresholdReached` event | Customer webhook endpoint returns `503` or times out for first 3 attempts before recovering | Outbound HTTP dispatcher under slow/failing remote target | DB connection released before HTTP call; worker logs `WebhookAttempt`, retries via exponential backoff (`1m,5m,15m,1h,6h`), supports manual replay | **`0` DB pool starvation**; valid HMAC-SHA256 `X-MeterFlow-Signature` verified on delivery; **`1` `WebhookDelivery` row** regardless of retries/replays | `(M, M)` |
