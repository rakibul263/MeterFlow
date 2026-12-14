# MeterFlow — Academic Defence Slide Deck Content

Concise, presentation-ready slide bullets matching verified repository implementation and empirical test evidence.

---

## Slide 1 — Title: MeterFlow Usage-Based Billing Engine
- **Project:** Enterprise Usage-Based Billing Engine for SaaS & API Products (`BDT` & `USD`)
- **Architecture:** Spring Modulith 2.0.8 Modular Monolith · Java 21 LTS · Spring Boot 4.0.10
- **Data & Runtime:** PostgreSQL 17 (`87` tables, `V1`–`V12`) · Redis 7 · Spring Batch · Thymeleaf + Chart.js
- **Scale Target Envelope:** Designed for `<= 3.3 GiB` total Docker memory footprint on an 8 GB developer laptop

---

## Slide 2 — Why Usage-Based Billing Is Hard
- **Telemetry Uncertainty:** Client retries, duplicate keys, conflicting payloads, out-of-order timestamps, late arrivals past billing close (`72h` boundary)
- **Mathematical Fragility:** Floating-point drift across millions of micro-units, graduated vs volume bracket edge cases, fractional proration seconds, `INCLUSIVE` vs `EXCLUSIVE` VAT
- **Strict Financial Mutability Rules:** Finalized invoices must remain **immutable** even when disputes, credit notes, or late adjustments occur
- **Operational Decoupling:** High-speed API ingestion must not lock or stall behind slow month-end batch billing jobs

---

## Slide 3 — Requirements & Quality Targets
- **10 Functional Pillars (`FR1`–`FR10`):** Batch Ingestion & 72h Grace · 5 Aggregations + Filters · Configurable Pricing (`6` strategies) · Subscriptions & Proration · Partitioned Batch Billing · Credit Ledger & Disputes · `<60s` Live Spend & Threshold Alerts · Mock Payments & Day `1/3/7` Dunning · HMAC Webhooks + SSRF Guard · Immutable Plan Versions & Simulator
- **5 Quantitative Quality Attributes (`QA1`–`QA5`):**
  - `QA1`: `1M` events -> `0` double bills, `0.00` delta vs reference
  - `QA2`: `>= 2,000 EPS`, HTTP ack `p95 <= 100 ms`
  - `QA3`: `10,000` customer invoices in `<= 10 min`
  - `QA4`: New charge type without modifying existing pricing code
  - `QA5`: Single-call invoice trace + live spend within `<= 1%` of invoice

---

## Slide 4 — Enforced 14-Module Monolith Architecture
- **Why Not Microservices?** Eliminates 2PC across invoice + ledger + outbox commits, avoids network serialization during 10k billing loops, fits `~3.3 GiB` container cap
- **Automated Boundary Enforcement (`C6`):**
  - `ModularityTests` (`ApplicationModules.verify()`): **14 acyclic modules** (`shared` -> `identity`, `customer`, `metering`, `catalogue`, `subscription`, `invoicing`, `credits`, `livespend`, `payments`, `notification`, `webhook`, `simulation`, `reporting`)
  - `ArchitectureRulesTest`: **24 ArchUnit assertions** banning cycles, `@Autowired` field injection, internal package leaks, and `float`/`double` outside `shared`

---

## Slide 5 — Event Pipeline & Financial Correctness Invariants
- **Fast, Race-Free Ingestion:** JDBC `UNNEST ... ON CONFLICT (organization_id, idempotency_key) DO NOTHING RETURNING` + canonical SHA-256 `payload_hash` (`DUPLICATE_IGNORED` vs `IDEMPOTENCY_CONFLICT`) + chunked `outbox_events` (`FOR UPDATE SKIP LOCKED`)
- **Zero-Drift Math (`ADR-004`):** `Money(BigDecimal, CurrencyCode)` in `MathContext.DECIMAL128`, single `HALF_EVEN` scale-2 rounding
- **Database Immutability (`V7`/`V8`):** PostgreSQL triggers (`fn_prevent_*`) reject edits on `FINALIZED` invoices, credit notes, and signed `credit_ledger_entries`

---

## Slide 6 — Pricing Engine Patterns (`QA4` Open/Closed Proof)
- **Pattern Collaboration:**
  - **Strategy + Template Method:** `ChargeCalculator` + `AbstractChargeCalculator`
  - **Registry / Factory:** `ChargeCalculatorRegistry` injects `List<ChargeCalculator>` via Spring DI
  - **Composite + Visitor:** `PlanChargeComposite` + `PricingBreakdownVisitor` -> `PricingCalculationTraceResponse`
- **Empirical `QA4` Verification:** `PricingExtensionAndContractTest` plugs in `CustomPeakSurchargeStrategy` (`PEAK_SURCHARGE`) with **zero modifications** to core engine or existing calculators

---

## Slide 7 — Batch Billing, Live Spend, Dunning, Webhooks & UI
- **Spring Batch (`ADR-005`):** `BillingPartitioner` (`8` partitions, `4` workers, chunk `50`) + `uq_invoice_active_sub_period` prevents crash-restart duplicate bills
- **Live Spend (`ADR-006`):** Redis `PT60S` estimate cache + PG fallback (`0.0000%` deviation vs invoice, deduplicated `50/80/100%` alerts via `uq_bta_dedup`)
- **Dunning & Webhooks:** Persistent Day `1/3/7` retry rows (`MockPaymentProvider`) + SSRF DNS-rebinding guards, AES-256-GCM secrets & `HMAC-SHA256` webhooks + `invoice.finalised` / `payment.failed` / `usage.threshold_reached`
- **Admin & Customer Portals (`Phase 12`):** 17 `/admin/**` + 12 `/portal/**` server-rendered Thymeleaf + Chart.js routes protected by CSRF session auth

---

## Slide 8 — Empirical Verification & Candid Limitations
- **Verified Passing:**
  - `161 / 161` unit, slice, Modulith (`1/1`), & ArchUnit (`24/24`) tests
  - `13` Testcontainers `*IT` integration classes (`postgres:17-alpine` + `redis:7-alpine`, incl. `Phase12UiAndReportingIT`)
  - In-JVM Benchmarks: `BillingQa3BenchmarkTest` **`0.6853 s` (`10,000` calc, `16 MB` heap)**; `LiveSpendBenchmarkTest` **`2,000` runs in `447 ms` (`p99 1.67 ms`)**; `QA5` **`0.0000%` variance**
  - Real bugs caught & fixed: `V12` `scope_type` schema widening (`DEF-002`), PG17 null cast (`DEF-001`), Sec 7 CSRF alignment (`DEF-006`)
- **Transparently Unexecuted / Pending:**
  - Live Phase 13 Docker+PG+`k6` stress runs (`QA1 1M`, `QA2 2k EPS`, `QA3 10k live DB`) blocked by VM hardware (`3 CPUs / ~1.7 GiB Docker RAM`, missing `k6`)
  - `C10` instructor checkpoint pending prompt; pre-`fe274aa` Git history consolidated

---

## Slide 9 — Live Demonstration Plan (`4m 30s`)
1. `GET /actuator/health/readiness` + OpenAPI `/swagger-ui.html`
2. `POST /api/v1/usage-events/batch` -> `202 Accepted` -> replay -> `DUPLICATE_IGNORED` -> altered payload -> `207 IDEMPOTENCY_CONFLICT`
3. `/admin/invoices` -> single-call Calculation Trace (`/trace`) & `/admin/simulator` side-by-side plan comparison
4. `/portal/spend` & `/portal/budgets` -> live `ESTIMATE` badge & threshold alert audit

---

## Slide 10 — Future Roadmap & Discussion
- **Short-Term:** Full unthrottled Phase 13 benchmark run on `4+ CPU / 4+ GiB RAM` runner; execute `C10` live extension challenge
- **Production Hardening:** Scoped M2M `api_keys`, monthly `usage_events` table partitioning, live Payment Gateway adapter (`PaymentProvider` SPI), external penetration audit
- **Thank You — Ready for Technical Defence Q&A**
