# MeterFlow — Architecture Deep Dive Reference

Concise reference sheet for deep technical panel questioning across every critical subsystem.

---

## 1. Event Ingestion Pipeline (`metering`)
1. `UsageIngestionController` (`POST /api/v1/usage-events/batch` or `/api/v1/usage/events/batch`) enforces max payload bytes (`MeterFlowIngestionProperties`), JSON structure (`1..1,000` items), and caller org access.
2. `BatchIngestionService` validates items non-blockingly (`metricCode` active check via Redis/memory cache, valid non-negative quantities, timestamps within future clock skew tolerance), computes canonical SHA-256 `payload_hash` over `(organizationId, customerId, metricCode, normalizedQuantity, eventTimestampUtc, canonicalProperties)`.
3. `JdbcUsageEventStore` avoids JPA entity lifecycle overhead and executes a batched PostgreSQL `UNNEST(...) INSERT INTO usage_events ... ON CONFLICT (organization_id, idempotency_key) DO NOTHING RETURNING id, idempotency_key`.
4. Only winning inserted rows produce chunked records in `outbox_events` inside the **same DB transaction**. Conflicting keys inspect existing rows to classify `DUPLICATE_IGNORED` (`hash == existing`) vs `IDEMPOTENCY_CONFLICT` (`hash != existing`), returning `202 Accepted` or `207 Multi-Status`.

## 2. Aggregation Engine (`metering` + `V4`)
- **Outbox Drain:** `UsageOutboxScheduler` polls every `500 ms` default, locking batches with `SELECT ... FOR UPDATE SKIP LOCKED` to prevent worker stampedes.
- **Filter Evaluation (`MetricFilterEvaluator`):** Evaluates `EQ`, `NEQ`, `IN`, `NOT_IN`, `PREFIX`, `EXISTS`, `GT`, `LT` in-process inside Java without maintaining expensive GIN indexes on raw `usage_events.properties`.
- **Exact Aggregation Modes:**
  - `SUM` & `MAXIMUM`: `NUMERIC(24,6)` accumulation.
  - `COUNT`: Counts distinct accepted event rows tracked cleanly via `usage_aggregation_events` (`uq_agg_event_proc_scope`).
  - `UNIQUE_COUNT`: Inserts property hashes into `usage_aggregation_distinct_values` (`ON CONFLICT DO NOTHING`) for exact non-sampled cardinality across retries.
  - `LATEST_VALUE`: Applies monotonic tie-breaking `(event_timestamp > existing) OR (event_timestamp = existing AND usage_event_id > existing_id)` so out-of-order delayed events never overwrite newer observations.
- **Late Events (`LateArrivalClassifier`):** Checks period status against `PT72H` (`late-grace-window`): `<= 72h` past period close emits `LATE_WITHIN_GRACE` (`late_event_adjustments`); `> 72h` stamps `EXPIRED_BEYOND_GRACE` without financial mutation.

## 3. Pricing Engine (`catalogue` + `V5`)
- `PricingPlanVersion` states: `DRAFT -> PUBLISHED -> ARCHIVED`. Updating published components raises HTTP `409 Conflict`.
- `PricingCalculationEngine` resolves active strategies through `ChargeCalculatorRegistry` (`List<ChargeCalculator>` auto-wired via Spring): `FLAT_FEE`, `PER_UNIT`, `GRADUATED_TIER`, `VOLUME_TIER`, `PACKAGE`, `PER_SEAT`.
- `AbstractChargeCalculator` enforces shared currency (`BDT`/`USD`), deducts `FreeAllowance`, runs bracket/tier/package math inside `MathContext.DECIMAL128`, evaluates `MinimumCommitmentNode` via Composite `PlanChargeComposite`, rounds **once** via `HALF_EVEN` to scale `2`, and traverses nodes with `PricingBreakdownVisitor` to persist traceable tier allocations.

## 4. Subscriptions, Billing Runs & Credit Ledger (`subscription`, `invoicing`, `credits`)
- **Subscriptions (`subscription`):** `SubscriptionStateMachine` enforces `PENDING`, `TRIALING`, `ACTIVE`, `PAUSED`, `PAST_DUE`, `SUSPENDED`, `CANCELLED`, `EXPIRED`. Immediate upgrades/downgrades calculate second-accurate fractions via `ProrationCalculator`; `END_OF_PERIOD` flips wait for `SubscriptionLifecycleBatchProcessor`.
- **Billing Engine (`invoicing`):** `BillingBatchConfiguration` stages items (`BillingRunPreparationTasklet`), partitions across `8` grid slices (`BillingPartitioner`), processes chunks of `50` across `4` worker threads (`BillingWorkerProcessor/Writer`), isolates bad items (`FAILED`) via fault-tolerant skip policy, allocates sequential tenant numbers (`JdbcInvoiceNumberAllocator`), computes `TaxCalculator` (`EXCLUSIVE` or `INCLUSIVE`), and commits sealed `invoices` (`uq_invoice_active_sub_period`) protected by PostgreSQL `fn_prevent_*` immutability triggers (`V7`).
- **Credits (`credits`):** `credit_accounts` hold optimistic `@Version` + `balance >= 0` SQL checks backed by append-only `credit_ledger_entries`. `FefoGrantAllocator` consumes earliest-expiring grants first; finalized `credit_notes`, `disputes`, and `correction_requests` offset invoices transparently without editing historical rows.

## 5. Live Spend, Dunning, Webhooks, Simulator & UI (`livespend`, `payments`, `webhook`, `simulation`, `reporting`)
- **Live Spend:** Redis (`PT60S` TTL) caches estimates built from the exact `PricingEngineApi` + `TaxEstimationApi`, falling back transparently to PostgreSQL on cache miss (`0.0000%` error in `LiveSpendServicesAndQa5ReconciliationTest`). `budget_threshold_alerts` enforces `uq_bta_dedup` across `50%`/`80%`/`100%` thresholds.
- **Payments & Dunning:** `MockPaymentProvider` simulates deterministic outcomes (`PlatformMockPaymentController`). Initial failures open `dunning_records` scheduling `payment_retries` at Day `1`, `3`, and `7`, progressing `ACTIVE -> PAST_DUE -> SUSPENDED` via `SubscriptionDunningApi` and reactivating upon settlement.
- **Webhooks & Simulator:** `WebhookEndpointService` encrypts secrets with AES-256-GCM (`AesGcmSecretEncryptor`), guards outbound calls against SSRF & DNS rebinding (`WebhookUrlValidator`, `JdkWebhookDnsResolver`), signs payloads with `HMAC-SHA256`, and retries 7 times with exponential backoff (`60s..86400s`). `PricingSimulationService` runs read-only historical comparisons without mutating invoices.
- **Dual Portals (`reporting`):** Server-rendered Thymeleaf + Chart.js (`/admin/**` 17 routes, `/portal/**` 12 routes) consuming `/api/v1/reporting/**` with CSRF session authentication strictly decoupled from Bearer API routes.
