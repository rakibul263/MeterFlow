# Limitations and Future Work

This document summarizes verified technical boundaries, unexecuted Phase 13 empirical loads, intentionally excluded production integrations, and concrete next engineering steps.

---

## 1. Documented Current Limitations

1. **Unfinished Live Phase 13 Benchmark Execution (VM Resource Constraint):**
   - [`docs/implementation/phase-13/environment-and-hardware.md`](../implementation/phase-13/environment-and-hardware.md) documents that the local execution environment was constrained to **3 CPUs / ~1.7 GiB Docker VM RAM** without the `k6` CLI binary installed, causing container instability during full-stack stress tests.
   - As a result, while `BillingQa3BenchmarkTest` (`0.6853 s` for `10,000` in-JVM calculations), `LiveSpendBenchmarkTest` (`2,000` evaluations in `447 ms`, `p99 = 1.67 ms`), and `LiveSpendServicesAndQa5ReconciliationTest` (`0.0000%` deviation) passed inside the JVM and Testcontainers ITs verified functional behavior per phase, **live containerized `k6` 2,000 EPS (QA2)**, **1M-event PostgreSQL E2E reconciliation (QA1)**, and **10,000-customer live PostgreSQL batch timing (QA3)** remain **Pending Execution** on an unthrottled host.
2. **Pre-Import Git History & Pending Instructor Checkpoint (`C10`, `C11`):**
   - Branch `master` begins at consolidated Phase 0–12 import [`fe274aa`](../../pom.xml); atomic per-phase commits prior to consolidation are unavailable.
   - No instructor checkpoint change request (`C10`) has been issued or recorded yet.
3. **Authentication Credentials for Machine Telemetry Producers:**
   - Phase 2 consolidated service access around JWT Bearer tokens (`POST /api/v1/auth/login`) and browser cookies (`METERFLOW_SESSION`). Dedicated long-lived rotatable M2M `api_keys` (sketched optionally in Phase 0 `erd.md`) are not yet implemented; automated telemetry clients authenticate via service user accounts + JWT refresh tokens.
4. **Local Mocked External Gateways:**
   - Payments execute deterministically against `MockPaymentProvider` (`payments`), notifications store persisted in-app `notifications` (`notification`), and no live Stripe/SSLCommerz, SMTP/SendGrid, or Twilio integrations exist.
5. **Security & Compliance Certification:**
   - Automated slice/integration security suites verify RBAC, IDOR checks, AES-256-GCM webhook secret storage, SSRF DNS checks, and CSRF separation, but no external penetration test or formal PCI-DSS / SOC 2 audit has been completed.
6. **Table Partitioning for Multi-Year Event Retention:**
   - `usage_events` (`V3`) relies on UUIDv7 sequential primary keys and targeted composite/partial indexes; declarative PostgreSQL range partitioning by month (`PARTITION BY RANGE (event_timestamp)`) and automated cold archival were deferred beyond current scope.

---

## 2. Recommended Engineering Roadmap

| Horizon | Priority Initiative | Technical Justification |
|---|---|---|
| **Immediate** | Execute Phase 13 QA1 (`1M`), QA2 (`k6 2,000 EPS`), & QA3 (`10k PG`) on full Docker host (`>= 4 CPUs / 4+ GiB RAM`) | Converts architectural & in-JVM confidence into full end-to-end empirical benchmark artifacts under `docs/implementation/phase-13/`. |
| **Near Term** | Dedicated Scoped Machine API Keys (`mf_live_...` prefix + SHA-256 hash lookup) | Eliminates JWT expiration churn for customer server-to-server usage ingestion producers while preserving org/permission scoping. |
| **Medium Term** | Declarative Monthly Partitioning on `usage_events` & Archive Pipeline | Prevents multi-year B-tree bloat at tens of millions of events while keeping recent 90-day partitions memory-resident. |
| **Production Hardening** | Real Payment Provider Adapter (`StripePaymentProvider`) & Pluggable Tax Jurisdiction Rules | Implements existing `PaymentProvider` SPI (`payments`) and extends `TaxRule` lookup for regional/multi-rate sales tax & GST compliance. |
| **Operational Scale** | External `outbox_events` / Debezium Streaming Consumer & Vault KMS | Supports multi-instance worker scaling and hardware-backed KMS key rotation for webhook secret encryption (`AesGcmSecretEncryptor`). |
