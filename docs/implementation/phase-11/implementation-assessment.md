# MeterFlow — Phase 11 Implementation Assessment

## 1. Inspection Scope & Source Basis

Before implementing **Phase 11 — Webhooks and Pricing Simulation**, existing MeterFlow modules (Phases 0–10), `pom.xml`, Flyway migrations `V1`–`V10`, `.env.example`, Spring profiles (`application*.yml`), domain events, Pricing Engine dry-run contracts, Invoicing traces, and Phase 0 design documentation ([module-dependencies.md](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/architecture/module-dependencies.md), [data-flow.md](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/architecture/data-flow.md), [erd.md](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/database/erd.md), [data-dictionary.md](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/database/data-dictionary.md), [api-contract.md](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/api/api-contract.md), [implementation-roadmap.md](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/planning/implementation-roadmap.md), and [ADR-003](file:///Users/shuvo/Programming/Projects/MeterFlow/docs/adr/ADR-003-transactional-outbox.md)) were inspected in full.

---

## 2. Existing Reusable Components

| Phase / Module | Inspected Existing Artifact | Phase 11 Reuse |
|---|---|---|
| **Shared (`shared`)** | [Money.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/domain/Money.java), [CurrencyCode.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/domain/CurrencyCode.java), [ClockProvider.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/api/ClockProvider.java), [OutboxWriter.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/api/OutboxWriter.java), [AuditRecorder.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/api/AuditRecorder.java), [CommandIdempotencyApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/api/CommandIdempotencyApi.java), [PagedResponse.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/api/PagedResponse.java) | `BDT`/`USD` decimal precision (`DECIMAL128` + `HALF_EVEN`), UTC clock, audit logs, RFC 9457 Problem Details, pagination |
| **Customer (`customer`)** | [OrganizationAccessApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/customer/api/OrganizationAccessApi.java), [OrganizationPermission.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/customer/api/OrganizationPermission.java), [OrganizationPermissionPolicy.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/customer/api/OrganizationPermissionPolicy.java) | Multi-tenant RBAC (`API_INTEGRATION_MANAGE` for webhook mutations & replay, `BILLING_MANAGE` for pricing simulations, `ORG_READ` for queries) |
| **Invoicing (`invoicing`)** | [InvoiceFinalizedEvent.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/api/InvoiceFinalizedEvent.java), [InvoiceQueryApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/api/InvoiceQueryApi.java), [InvoiceTraceResponse.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/api/InvoiceTraceResponse.java), [TaxEstimationApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/api/TaxEstimationApi.java) | Source event for `invoice.finalised`, baseline invoice header/line/tax traces (`usageAggregationId` & `usageAggregationRevision`), and read-only tax estimation |
| **Payments (`payments`)** | [PaymentFailedEvent.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/api/PaymentFailedEvent.java) | Authoritative Spring Modulith + outbox event triggering `payment.failed` deliveries |
| **Live Spend (`livespend`)** | [BudgetThresholdReachedEvent.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/api/BudgetThresholdReachedEvent.java) | Authoritative Spring Modulith + outbox event (`outboxEventId`) triggering `usage.threshold_reached` deliveries |
| **Metering (`metering`)** | [UsageAggregationQueryApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/api/UsageAggregationQueryApi.java), [MetricCatalogueApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/api/MetricCatalogueApi.java) | Read-only historical usage aggregation lookup by `(id)` or `(customerId, metricId, granularity, windowStart, windowEnd)` and revision tracking |
| **Catalogue (`catalogue`)** | [PricingEngineApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/api/PricingEngineApi.java), [PlanCatalogueQueryApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/api/PlanCatalogueQueryApi.java) | `evaluateDryRun(..., allowDraftPreview = false)` reuses exact Strategy, Tier, Allowance, Package, Commitment, and HALF_EVEN logic without persisting or mutating pricing calculations |
| **Subscription (`subscription`)** | [SubscriptionQueryApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/api/SubscriptionQueryApi.java) | Historical subscription and billing period window resolution |

---

## 3. Outbox, Event Contracts & Module Dependency Resolution

### 3.1 Webhook Module Dependencies (`livespend::api` Addition)
- **Inspected Gap**: [webhook/package-info.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/webhook/package-info.java) currently declares `invoicing::api` and `payments::api` but omits `livespend::api`, because threshold alerts moved from `invoicing` into `com.meterflow.livespend` in Phase 9 (`BudgetThresholdReachedEvent`).
- **Resolution**: Add `"livespend::api"` and `"shared::domain"` to `webhook/package-info.java`. Because `livespend` never depends on `webhook`, the 14-module DAG remains strictly acyclic (`ModularityTests` + `ArchitectureRulesTest`).

### 3.2 Simulation Module Dependencies (`invoicing::api` & `shared::domain` Addition)
- **Inspected Gap**: [simulation/package-info.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/simulation/package-info.java) allows `{shared::{exception,api}, customer::api, catalogue::api, metering::api, subscription::api}` but omits `"shared::domain"` and `"invoicing::api"`. However, Phase 11 requires comparing original invoices against simulated plan charges, tracing historical `usageAggregationRevision` snapshots stored in `invoice_lines`, and evaluating comparable tax rules (`TaxEstimationApi`).
- **Resolution**: Add `"shared::domain"` and `"invoicing::api"` (strictly read-only facades `InvoiceQueryApi` and `TaxEstimationApi`, zero invoice writes) to `simulation/package-info.java`. Because `invoicing` does not depend on `simulation`, the module graph remains 100% acyclic while eliminating duplicate invoice/tax logic.

### 3.3 Webhook Durable Outbox & Fan-Out Strategy
- Upstream modules (`invoicing`, `payments`, `livespend`) already publish Spring Modulith transactional domain events (`event_publication`) alongside transactional `outbox_events` (`UsageOutboxRelay` only drains `USAGE_BATCH` ingestion rows).
- Rather than duplicating business events or blocking upstream commits with HTTP calls:
  1. `WebhookEventIngestionListener` (`@ApplicationModuleListener`) consumes `InvoiceFinalizedEvent`, `PaymentFailedEvent`, and `BudgetThresholdReachedEvent` safely outside the originating commit.
  2. Canonical immutable payload JSON strings are serialized and persisted into `webhook_events` (`UNIQUE (source_event_id, event_type)`), preserving the exact raw byte representation (`raw_payload TEXT`) alongside `payload JSONB` so initial delivery, retries, and manual replays sign identical bytes.
  3. Subscribed active endpoints for `(organization_id, optional customer_id)` receive one `webhook_deliveries` row (`UNIQUE (webhook_event_id, webhook_endpoint_id)`).
  4. A bounded non-blocking worker (`WebhookDeliveryWorker`) claims due `PENDING` / `RETRY_SCHEDULED` rows via `FOR UPDATE SKIP LOCKED` with lease expiration for crash recovery, releases all DB connections prior to HTTP I/O, executes SSRF-checked HTTPS delivery, and persists attempt results in `REQUIRES_NEW` transactions.

---

## 4. Webhook Security & SSRF Mitigation Risks

1. **SSRF & DNS Rebinding**: Endpoint URLs are validated at registration/update **and re-resolved immediately before HTTP dispatch** via an injectable `WebhookDnsResolver` SPI blocking loopback (`127.0.0.0/8`, `::1`), link-local/cloud metadata (`169.254.0.0/16`, `fe80::/10`), RFC 1918 private (`10/8`, `172.16/12`, `192.168/16`), CGNAT (`100.64/10`), ULA (`fc00::/7`), unspecified/multicast, and non-`https` schemes outside explicit local development overrides. HTTP redirects are disabled (`HttpClient.Redirect.NEVER`) so `3xx` responses cannot bypass SSRF checks.
2. **Webhook Secret Encryption at Rest**: Add `AES-256-GCM` authenticated encryption (`AesGcmSecretEncryptor`) backed by typed validated property `meterflow.webhook.secret-encryption-key` (`METERFLOW_WEBHOOK_ENCRYPTION_KEY`, mandatory fail-fast on `prod` with no hardcoded production secret). Plaintext signing secrets are never returned after creation/rotation or written to logs.
3. **Secret Rotation Semantics**: Secrets live in versioned `webhook_endpoint_secrets` (`ACTIVE | GRACE | REVOKED`). By default, rotating creates a new `ACTIVE` secret and demotes the prior secret to `GRACE` so queued deliveries pinning that secret version remain verifiable unless `revokePreviousImmediately = true` is requested; manual replays sign using the endpoint's current `ACTIVE` secret.
4. **Timeout & Bounded Body Protection**: Outgoing requests enforce bounded connect (`3s`) and read (`5s`) timeouts plus streaming response cap (`<= 4096` bytes) to prevent thread/memory exhaustion.

---

## 5. Retry Policy & Pricing Simulation Limitations

### 5.1 Webhook Exponential Backoff
- Matches Phase 11 specification: Attempt 1 immediate; subsequent retries on retryable HTTP `5xx`, `429`, connection, or timeout errors at `1m, 5m, 15m, 1h, 6h, 24h` (max `7` attempts total before `FAILED_PERMANENTLY`). Non-`429` HTTP `4xx` responses and SSRF rejections transition directly to `FAILED_PERMANENTLY`. Valid `Retry-After` integer headers on `429` clamp safely within `[1s, 24h]`.

### 5.2 Historical Aggregation & Pricing Simulation Limitations Discovered
1. **Single-Row Per-Window Aggregation Revision Overwrite (`usage_aggregations`)**:
   - Inspection of Phase 4 (`V4`) and [AggregationUsageAdapter.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/infrastructure/AggregationUsageAdapter.java) confirms `usage_aggregations` keeps the latest `result_revision` per `(org, customer, metric, granularity, windowStart, windowEnd)`. Finalized `invoice_lines` snapshot `usage_aggregation_id` and `usage_aggregation_revision` at billing time, but if subsequent 72h late events increment `result_revision`, historical snapshots of the earlier revision number are not stored separately.
   - **Simulator Resolution**: Load persisted Phase 4 aggregations strictly read-only (`findAggregationById` / `findAggregation`, never invoking mutating `recomputeWindow`), compare `originalAggregationRevision` vs `currentAggregationRevision`, explicitly surface any `revisionDriftDetected` flag and revision numbers in the comparison output, and fail cleanly (`422 MISSING_HISTORICAL_AGGREGATION`) if an alternative plan requires a metric with zero persisted historical aggregation data.
2. **Comparison Basis Normalization**:
   - Finalized invoices may include Phase 6 mid-cycle `PRORATION_ADJUSTMENT` lines and Phase 8 post-invoice credits. The simulator aligns baseline and candidate outputs on the `PRE_TAX_PRICING_ENGINE_EQUIVALENT` basis (isolating prorations and wallet credits separately) and marks tax comparable only when `TaxEstimationApi` resolves an unambiguous non-mixed tax result.
3. **Mock/Test Infrastructure Note**:
   - All Phase 11 unit, SSRF/DNS-rebinding, Wire/HTTP local mock server (`com.sun.net.httpserver.HttpServer`), HMAC verification, WebMvc slice, ArchUnit, and Spring Modulith tests run deterministically via `mvn test`; live Testcontainers execution (`*IT`) remains subject to host Docker availability (`>2.5 GiB` disk / daemon health).
