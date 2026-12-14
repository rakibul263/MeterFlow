# Module Dependency Map (Spring Modulith)

MeterFlow enforces a **strictly acyclic directed dependency graph (DAG)** across its 14 modules (`credits` separated cleanly in Phase 8 and `livespend` separated cleanly in Phase 9 alongside the 12 Phase 0 baseline modules). All inter-module calls target only exported `<module>.api` facades or Spring Modulith domain events. Direct cross-module repository access or cyclical dependencies fail automated build checks (`ApplicationModules.verify()` + ArchUnit).

---

## Module Dependency Diagram

```mermaid
flowchart TB
    SHARED["shared (Domain Primitives & Outbox Infrastructure)"]

    CUSTOMER["customer"]
    CATALOGUE["catalogue"]

    IDENTITY["identity"]
    METERING["metering"]
    PAYMENTS["payments"]

    SUBSCRIPTION["subscription"]
    INVOICING["invoicing"]
    CREDITS["credits"]
    LIVESPEND["livespend"]
    SIMULATION["simulation"]

    NOTIFICATION["notification"]
    WEBHOOK["webhook"]
    REPORTING["reporting"]

    CUSTOMER --> SHARED
    CATALOGUE --> SHARED

    IDENTITY --> SHARED
    IDENTITY --> CUSTOMER

    METERING --> SHARED
    METERING --> CUSTOMER

    SUBSCRIPTION --> SHARED
    SUBSCRIPTION --> CUSTOMER
    SUBSCRIPTION --> CATALOGUE
    SUBSCRIPTION --> METERING

    INVOICING --> SHARED
    INVOICING --> CUSTOMER
    INVOICING --> CATALOGUE
    INVOICING --> SUBSCRIPTION
    INVOICING --> METERING

    CREDITS --> SHARED
    CREDITS --> CUSTOMER
    CREDITS --> METERING
    CREDITS --> CATALOGUE
    CREDITS --> SUBSCRIPTION
    CREDITS --> INVOICING

    PAYMENTS --> SHARED
    PAYMENTS --> CUSTOMER
    PAYMENTS --> SUBSCRIPTION
    PAYMENTS --> INVOICING
    PAYMENTS --> CREDITS

    LIVESPEND --> SHARED
    LIVESPEND --> CUSTOMER
    LIVESPEND --> METERING
    LIVESPEND --> CATALOGUE
    LIVESPEND --> SUBSCRIPTION
    LIVESPEND --> INVOICING
    LIVESPEND --> CREDITS

    SIMULATION --> SHARED
    SIMULATION --> CUSTOMER
    SIMULATION --> CATALOGUE
    SIMULATION --> METERING
    SIMULATION --> SUBSCRIPTION
    SIMULATION --> INVOICING

    NOTIFICATION --> SHARED
    NOTIFICATION -. "Events" .-> METERING
    NOTIFICATION -. "Events" .-> SUBSCRIPTION
    NOTIFICATION -. "Events" .-> INVOICING
    NOTIFICATION -. "Events" .-> PAYMENTS
    NOTIFICATION -. "Events: BudgetThresholdReached" .-> LIVESPEND

    WEBHOOK --> SHARED
    WEBHOOK --> CUSTOMER
    WEBHOOK -. "Events: InvoiceFinalized" .-> INVOICING
    WEBHOOK -. "Events: PaymentFailed" .-> PAYMENTS
    WEBHOOK -. "Events: BudgetThresholdReached" .-> LIVESPEND

    REPORTING --> SHARED
    REPORTING --> IDENTITY
    REPORTING --> CUSTOMER
    REPORTING --> CATALOGUE
    REPORTING --> METERING
    REPORTING --> SUBSCRIPTION
    REPORTING --> INVOICING
    REPORTING --> CREDITS
    REPORTING --> LIVESPEND
    REPORTING --> PAYMENTS
    REPORTING --> NOTIFICATION
    REPORTING --> WEBHOOK
    REPORTING --> SIMULATION
```

> **Cycle Prevention Highlight**: Notice the Layer 5 boundary of `payments`: after Phase 8 separated `credits` above `invoicing`, Phase 10 removed the unused `"payments::api"` placeholders from `subscription` and `invoicing` so `payments` sits cleanly alongside `livespend`, consuming `customer::api`, `subscription::api` (`SubscriptionDunningApi`), `invoicing::api` (`InvoiceQueryApi`, `InvoiceFinalizedEvent`), and `credits::api` (`CreditQueryApi`, credit settlement events) while `notification`, `webhook`, and `reporting` depend purely upward on `payments::api`. Zero module cycles exist (`ModularityTests` + `ArchitectureRulesTest` verified).

---

## Complete Module Specification Matrix

### 1. `shared`
- **Responsibilities**: Cross-cutting value objects (`Money`, `CurrencyCode`), security claim DTOs (`CurrentActor`, `RoleName`), pagination contracts (`PagedResponse`), deterministic `ClockProvider`, UUIDv7 generator, `OutboxEvent` / `AuditLog` infrastructure.
- **Owned Entities**: `OutboxEvent`, `AuditLog` (plus Spring Modulith `EventPublication`).
- **Public Interfaces**: `Money`, `CurrencyCode`, `CurrentActorAccessor`, `ClockProvider`, `OutboxPublisher`, `AuditRecorder`, `PagedResponse`.
- **Events Published / Consumed**: Infrastructure dispatcher publishes outbox payloads internally; consumes none.
- **Dependencies**: None (Root Layer 0).
- **Forbidden Dependencies**: **All business modules (`identity`, `customer`, `metering`, `catalogue`, `subscription`, `invoicing`, `payments`, `notification`, `webhook`, `simulation`, `reporting`)**. Must never become a dumping ground for business rules.

### 2. `customer`
- **Responsibilities**: Customer master lifecycle (`ACTIVE`, `SUSPENDED`, `CLOSED`), billing profiles, tax profiles, and spend alert budgets.
- **Owned Entities**: `Customer`, `CustomerBillingProfile`, `CustomerTaxProfile`, `CustomerBudget`.
- **Public Interfaces**: `CustomerLookupApi` (customer existence, currency, tax profile, budget lookup), `CustomerAccountService`.
- **Events Published**: `CustomerCreatedEvent`, `CustomerBudgetUpdatedEvent`, `CustomerStatusChangedEvent`.
- **Events Consumed**: `AccountSuspensionRequestedEvent`, `AccountReactivationRequestedEvent` (via `payments` events if `customer` suspends at account level — wait: to keep `customer` below `payments` with zero cycle, account-level suspension is orchestrated via `payments` calling `customer.api.CustomerStatusApi` or `customer` NOT depending on `payments`! **Design choice**: `payments` invokes `customer.api.CustomerStatusApi` when Day 7 dunning triggers account suspension/reactivation, keeping `customer -> shared` strictly clean!).
- **Dependencies**: `shared`.
- **Forbidden Dependencies**: `identity`, `metering`, `catalogue`, `subscription`, `invoicing`, `payments`, `webhook`, `notification`, `simulation`, `reporting`.

### 3. `catalogue`
- **Responsibilities**: Pricing plans, immutable plan versions, charge definitions/configurations, pricing tiers, free allowances, minimum commitments, extensible `PricingEngine`, and persisted pricing calculations (Phase 5). Tax rules remain deferred until Phase 7 Invoicing.
- **Owned Entities**: `PricingPlanEntity`, `PricingPlanVersionEntity`, `PricingComponentEntity`, `ChargeConfigurationEntity`, `TierDefinitionEntity`, `FreeAllowanceEntity`, `MinimumCommitmentEntity`, `PricingCalculationEntity`, `PricingCalculationLineEntity`, `PricingCalculationTierAllocationEntity`.
- **Public Interfaces**: `PricingEngineApi`, `PlanCatalogueQueryApi`, `ChargeCalculator` (SPI).
- **Events Published**: None in Phase 5 (`PricingPlanVersionPublishedEvent` deferred until Phase 6+ if required).
- **Events Consumed**: None.
- **Dependencies**: `shared::{api, domain, exception}`, `customer::api` (tenant ownership & RBAC via `OrganizationAccessApi`), `metering::api` (`UsageAggregationQueryApi`, `MetricCatalogueApi` for Phase 4 usage contract resolution). *(Updated from Phase 0 `shared`-only sketch once Phase 2 multi-tenancy and Phase 5 calculation traceability against Phase 4 aggregations were established; zero cycles introduced because neither `customer` nor `metering` depends on `catalogue`.)*
- **Forbidden Dependencies**: `subscription`, `invoicing`, `payments`, `identity`, `webhook`, `notification`, `simulation`, `reporting`.

### 4. `identity`
- **Responsibilities**: User credentials, BCrypt/Argon2 password hashing, JWT / session authentication, API key management, role assignments, `CustomerUser` mapping.
- **Owned Entities**: `User`, `Role`, `UserRole`, `CustomerUser`, `ApiKey`.
- **Public Interfaces**: `AuthService`, `UserAdministrationApi`, Spring Security `Authentication` filter populating `CurrentActor`.
- **Events Published**: `UserAuthenticatedEvent`, `ApiKeyRevokedEvent`.
- **Events Consumed**: None.
- **Dependencies**: `shared`, `customer` (validates `customerId` exists when binding `CustomerUser` or customer-scoped API key).
- **Forbidden Dependencies**: `metering`, `catalogue`, `subscription`, `invoicing`, `payments`, `notification`, `webhook`, `simulation`, `reporting`.

### 5. `metering`
- **Responsibilities**: High-speed usage batch ingestion (`POST /api/v1/usage-events/batch`), `(customer_id, idempotency_key)` deduplication, configurable `MetricDefinition`/`MetricFilter`, async metric aggregation (`SUM`, `COUNT`, `MAXIMUM`, `UNIQUE_COUNT`, `LATEST_VALUE`), 72-hour late-event classification, and `UsageAdjustment` creation.
- **Owned Entities**: `UsageEvent`, `MetricDefinition`, `MetricFilter`, `UsageAggregation`, `UsageAggregationDistinctValue`, `UsageAdjustment`, `IdempotencyRecord` (non-usage command key store / retention metadata).
- **Public Interfaces**: `UsageIngestionService`, `MetricCatalogueApi`, `UsageAggregationQueryApi`, `UsageAdjustmentApi`.
- **Events Published**: `UsageEventsBatchStoredEvent` (via `outbox_events`), `UsageAggregatedEvent`, `LateUsageAdjustmentCreatedEvent`.
- **Events Consumed**: `SubscriptionPeriodClosedEvent` (optional period boundary sync; or `metering` inspects period timestamps via query/sync), `PricingPlan` independent. Wait — check cycle! If `invoicing` depends on `metering` AND `subscription` is below `invoicing`, `metering` must NOT depend on `invoicing` or `subscription`! How does `metering` know billing period boundaries for late-event classification?
  - **Clean Solution**: Either (a) `metering` exposes `UsageAggregationApi`, while `subscription` / `invoicing` pushes/syncs open/closed `SubscriptionPeriod` boundary records into a `metering` projection via `SubscriptionPeriodOpenedEvent` / `BillingPeriodFinalizedEvent`? Wait: if `metering` depends on `subscription.api` for period events, let's check our DAG: `invoicing -> subscription` and `invoicing -> metering` and `subscription` does NOT depend on `metering`! So `metering -> subscription.api` (or `metering` reads a local `metering_period_windows` projection synced from `SubscriptionPeriodOpenedEvent` / `InvoiceFinalizedEvent`? Wait: if `metering` listened to `InvoiceFinalizedEvent` from `invoicing`, `metering -> invoicing` WOULD create a cycle with `invoicing -> metering`!).
  - **Zero-Cycle Resolution**: `subscription` publishes `SubscriptionPeriodCreatedEvent` (which contains `periodStart`, `periodEnd`, `graceEndsAt = periodEnd + 72h`). Even better: `metering` depends ONLY on `shared` and `customer`! When `subscription` opens or closes a period, or when `invoicing` finalizes a period invoice, **`subscription`/`invoicing` calls `metering.api.MeteringPeriodWindowApi.registerPeriodStatus(customerId, subscriptionId, periodStart, periodEnd, finalizedAt)`**! Because `subscription -> metering`? Wait: if `subscription` calls `metering.api` AND `invoicing` calls `metering.api` and `subscription.api`, let's verify:
    - `metering` depends ONLY on `shared`, `customer`!
    - `subscription` depends on `shared`, `customer`, `catalogue`, `metering` (registers period windows on creation/rollover/cancellation!), `payments` (events).
    - `invoicing` depends on `shared`, `customer`, `catalogue`, `metering` (notifies `metering` when period invoice finalizes so late events > `finalized_at` create `UsageAdjustment`, and marks adjustments `BILLED`), `subscription`, `payments`.
    - Check cycles: `metering` -> {`shared`, `customer`}; `subscription` -> {`metering`, `catalogue`, `customer`, `payments`, `shared`}; `invoicing` -> {`subscription`, `metering`, `catalogue`, `customer`, `payments`, `shared`}. **STILL 100% ACYCLIC!!** That's ultra-clean and makes `metering` completely independent of `invoicing` and `subscription`!
- **Dependencies**: `shared`, `customer`.
- **Forbidden Dependencies**: `catalogue`, `subscription`, `invoicing`, `payments`, `identity`, `notification`, `webhook`, `simulation`, `reporting`.

### 6. `payments` (Phase 10 Payments & Dunning Architecture)
- **Responsibilities**: Operational invoice settlement tracking (`invoice_payment_statuses`) preserving finalized `invoices` immutability, provider-agnostic `PaymentProvider` SPI & deterministic `MockPaymentProvider`, split-transaction payment execution (`TX1 -> Gateway -> TX2`), Day 1 / Day 3 / Day 7 persistent retry scheduling (`FOR UPDATE SKIP LOCKED`), customer account payment standing (`customer_payment_accounts`), and conservative multi-invoice reactivation orchestration (`SubscriptionDunningApi`).
- **Owned Entities**: `PaymentEntity`, `PaymentAttemptEntity`, `InvoicePaymentStatusEntity`, `DunningRecordEntity`, `PaymentRetryEntity`, `DunningHistoryEntity`, `CustomerPaymentAccountEntity`, `CustomerPaymentStatusHistoryEntity`.
- **Public Interfaces**: `PaymentQueryApi`, `PaymentProvider`, `PaymentController`, `DunningController`, `PlatformMockPaymentController` (test/admin opted-in only).
- **Events Published**: `PaymentInitiatedEvent`, `PaymentSucceededEvent`, `PaymentFailedEvent`, `DunningRetryScheduledEvent`, `DunningRetryExecutedEvent`, `DunningEscalatedEvent`, `DunningResolvedEvent`, `AccountPaymentStatusChangedEvent` (+ `outbox_events`).
- **Events Consumed**: `InvoiceFinalizedEvent` (`invoicing::api`), `CreditAppliedToInvoiceEvent` & `CreditNoteFinalizedEvent` (`credits::api`).
- **Dependencies**: `shared::{api, domain, exception}`, `customer::api`, `subscription::api`, `invoicing::api`, `credits::api`. *(Refined cleanly in Phase 10 from the pre-Phase-8 split sketch so `payments` reads finalized invoices via `InvoiceQueryApi` and credit balances via `CreditQueryApi` without cycles.)*
- **Forbidden Dependencies**: `catalogue`, `metering`, `livespend`, `identity`, `webhook`, `notification`, `simulation`, `reporting`.

### 7. `subscription`
- **Responsibilities**: Customer subscription provisioning pinned to immutable `PUBLISHED` plan versions, configurable trial lifecycle (`TrialConfiguration`), calendar-anchored billing period management (`BillingPeriodCalculator`), immediate mid-cycle proration (`ProrationCalculator`) and end-of-period scheduled changes, pause/resume/cancel and Phase 10 dunning transitions (`PAST_DUE`, `SUSPENDED`, reactivation via `SubscriptionStateMachine`), ACID command idempotency (`idempotency_records`), bounded skip-locked batch lifecycle scheduling (`SubscriptionLifecycleBatchProcessor`), and immutable subscription history (`subscription_history`).
- **Owned Entities**: `SubscriptionEntity`, `SubscriptionPeriodEntity`, `SubscriptionChangeEntity`, `ProrationAdjustmentEntity`, `SubscriptionHistoryEntity`, `TrialConfigurationEntity`.
- **Public Interfaces**: `SubscriptionQueryApi`, `SubscriptionDunningApi`, `SubscriptionPeriodBoundaryProvider` (implements Phase 3 `BillingPeriodBoundaryProvider` for closed period late-arrival grace classification).
- **Events Published**: `SubscriptionCreatedEvent`, `SubscriptionChangedEvent`, `SubscriptionPeriodClosedEvent`, `TrialConvertedEvent`, `TrialExpiredEvent`.
- **Events Consumed**: None.
- **Dependencies**: `shared::{api, domain, exception}`, `customer::api` (`OrganizationAccessApi`), `catalogue::api` (`PlanCatalogueQueryApi`), `metering::api` (`BillingPeriodBoundaryProvider`).
- **Forbidden Dependencies**: `invoicing`, `credits`, `payments`, `identity`, `notification`, `webhook`, `simulation`, `reporting`.

### 8. `invoicing`
- **Responsibilities**: Spring Batch 6 partitioned & restartable billing runs (`BillingRunService`, `BillingBatchConfiguration`), draft invoice computation (`InvoiceDraftCalculator`, Builder & Visitor patterns), configurable effective-dated tax/VAT evaluation (`TaxCalculator`, `TaxRuleService`, `TaxEstimationApi`), atomic sequential invoice numbering (`JdbcInvoiceNumberAllocator`), proration single-consumption protection (`invoice_proration_consumptions`), 1-call invoice explanation tracing (`InvoiceTraceResponse`), finalized invoice immutability (state machine + PostgreSQL trigger), and transactional outbox event emission (`InvoiceFinalizedEvent` + `OutboxWriter`).
- **Owned Entities**: `BillingRunEntity`, `BillingRunItemEntity`, `TaxRuleEntity`, `InvoiceEntity`, `InvoiceLineEntity`, `InvoiceTaxLineEntity`, `InvoiceProrationConsumptionEntity`, `InvoiceHistoryEntity`, plus Spring Batch `BATCH_*` and `invoice_sequences` metadata.
- **Public Interfaces**: `InvoiceQueryApi`, `TaxEstimationApi`, `BillingRunController`, `InvoiceController`, `TaxRuleController`.
- **Events Published**: `InvoiceFinalizedEvent`, `TaxRuleChangedEvent` (Spring Modulith transactional publication + `invoice.finalized` outbox payload).
- **Events Consumed**: None.
- **Dependencies**: `shared::{api, domain, exception}`, `customer::api` (`OrganizationAccessApi`), `catalogue::api` (`PlanCatalogueQueryApi`, `PricingEngineApi`), `metering::api` (`UsageAggregationQueryApi`, `MetricCatalogueApi`), `subscription::api` (`SubscriptionQueryApi`).
- **Forbidden Dependencies**: `identity`, `payments`, `credits`, `notification`, `webhook`, `simulation`, `reporting`.

### 8b. `credits` (Phase 8 Module Separation)
- **Responsibilities**: Customer currency-scoped prepaid credit accounts, append-only immutable credit ledger (`trg_credit_ledger_immutable`), administrative grants & externally confirmed funding, FEFO credit expiration scheduler, atomic credit application & reversal against finalized invoices (`invoice_credit_summaries`), immutable sequentially numbered `CreditNote` lifecycle & settlement modes, auditable `Dispute` and active-scope-exclusive `CorrectionRequest` workflows, Phase 10-ready `RefundRecord`s, and idempotent 72h late-event financial adjustments pinned to historical pricing plan versions.
- **Owned Entities**: `CreditAccountEntity`, `CreditLedgerEntryEntity`, `CreditGrantEntity`, `CreditExpirationEntity`, `InvoiceCreditSummaryEntity`, `CreditApplicationEntity`, `CreditApplicationAllocationEntity`, `CreditNoteEntity`, `CreditNoteLineEntity`, `DisputeEntity`, `DisputeHistoryEntity`, `CorrectionRequestEntity`, `CorrectionApprovalEntity`, `CreditReversalEntity`, `RefundRecordEntity`, `LateEventAdjustmentEntity`, plus `credit_note_sequences`.
- **Public Interfaces**: `CreditQueryApi`, `CreditAccountAndApplicationController`, `CreditNoteController`, `DisputeAndCorrectionController`.
- **Events Published**: `CreditGrantedEvent`, `CreditAppliedToInvoiceEvent`, `CreditExpiredEvent`, `CreditNoteFinalizedEvent`, `DisputeResolvedEvent`, `LateEventAdjustmentRecordedEvent`, `CreditReversedEvent` (+ `outbox_events`).
- **Events Consumed**: `UsageAggregatedEvent` (`metering::api`).
- **Dependencies**: `shared::{api, domain, exception}`, `customer::api`, `metering::api`, `catalogue::api`, `subscription::api`, `invoicing::api`. *(Separated from `payments` and `invoicing` in Phase 8 so `credits` sits cleanly above `invoicing::api` without introducing cycles between `invoicing` and `payments`.)*
- **Forbidden Dependencies**: `identity`, `payments`, `notification`, `webhook`, `simulation`, `reporting`, `livespend`.

### 8c. `livespend` (Phase 9 Live Spend & Budgets Module)
- **Responsibilities**: Current billing-period spend estimation reusing Phase 4 aggregations, Phase 5 dry-run pricing (`PricingEngineApi.evaluateDryRun`), Phase 6 prorations, Phase 7 effective-dated tax estimation (`TaxEstimationApi`), and Phase 8 eligible credit balances (`CreditQueryApi`), tenant-prefixed Redis caching (`PT60S` TTL & fail-open PostgreSQL fallback), bounded background estimate refresh worker (`FOR UPDATE SKIP LOCKED`), rate-limited manual recalculation, configurable customer/subscription/metric budgets, durable `50/80/100%` threshold alert deduplication, and atomic transactional outbox emission.
- **Owned Entities**: `CustomerBudgetEntity` (`customer_budgets`), `SpendEstimateEntity` (`spend_estimates`), `BudgetThresholdAlertEntity` (`budget_threshold_alerts`).
- **Public Interfaces**: `LiveSpendQueryApi`, `LiveSpendController`, `BudgetController`.
- **Events Published**: `BudgetThresholdReachedEvent`, `BudgetUpdatedEvent` (+ `outbox_events` `usage.threshold_reached`).
- **Events Consumed**: `UsageAggregatedEvent` (`metering::api`), `SubscriptionCreatedEvent`/`SubscriptionChangedEvent`/`SubscriptionPeriodClosedEvent`/`TrialConvertedEvent`/`TrialExpiredEvent` (`subscription::api`), `InvoiceFinalizedEvent`/`TaxRuleChangedEvent` (`invoicing::api`), `CreditGrantedEvent`/`CreditAppliedToInvoiceEvent`/`CreditExpiredEvent`/`CreditNoteFinalizedEvent`/`CreditReversedEvent` (`credits::api`).
- **Dependencies**: `shared::{api, domain, exception}`, `customer::api`, `metering::api`, `catalogue::api`, `subscription::api`, `invoicing::api`, `credits::api`. *(Separated from `invoicing` and `customer` so live spend reads credits, taxes, pricing, and subscriptions without creating circular dependencies.)*
- **Forbidden Dependencies**: `identity`, `payments`, `notification`, `webhook`, `simulation`, `reporting`.

### 9. `simulation` (Phase 11 Pricing Plan Simulator)
- **Responsibilities**: Read-only historical pricing plan comparison against finalized invoices, subscription billing periods, or explicit customer windows via Phase 5 `PricingEngineApi.evaluateDryRun(..., false)`, persisted Phase 4 usage aggregations (detecting `result_revision` drift without triggering recomputation), and optional `TaxEstimationApi` normalization without mutating finalized invoices or subscriptions.
- **Owned Entities**: `PricingSimulationEntity` (`pricing_simulations`), `PricingSimulationLineEntity` (`pricing_simulation_lines`).
- **Public Interfaces**: `PricingSimulationQueryApi`, `PricingSimulationController`.
- **Events Published / Consumed**: None.
- **Dependencies**: `shared::{api, domain, exception}`, `customer::api`, `catalogue::api`, `metering::api`, `subscription::api`, `invoicing::api`. *(Refined in Phase 11 so `simulation` reads immutable `InvoiceTraceResponse` and `TaxEstimationApi` read-only from `invoicing::api` while remaining strictly forbidden from invoice/subscription writes and upstream-only from `reporting`.)*
- **Forbidden Dependencies**: `payments`, `credits`, `livespend`, `webhook`, `notification`, `identity`, `reporting`.

### 10. `notification`
- **Responsibilities**: Asynchronous alert formatting and deduplicated in-app notification persistence (`NotificationService`, `BudgetThresholdNotificationListener`); Phase 11/12 preference extensions.
- **Owned Entities**: `NotificationEntity` (`notifications`).
- **Public Interfaces**: `NotificationQueryApi`, `NotificationController`.
- **Events Published**: None.
- **Events Consumed**: `BudgetThresholdReachedEvent` (`livespend::api`), prepared for `InvoiceFinalizedEvent`, `PaymentFailedEvent`, `DunningEscalatedEvent`, `TrialExpiredEvent`.
- **Dependencies**: `shared::{api, domain, exception}`, `customer::api`, `metering::api`, `subscription::api`, `invoicing::api`, `payments::api`, `livespend::api`.
- **Forbidden Dependencies**: `catalogue`, `identity`, `webhook`, `simulation`, `reporting`.

### 11. `webhook` (Phase 11 Webhook Delivery Subsystem)
- **Responsibilities**: Tenant-scoped webhook endpoint registration & event subscription (`invoice.finalised`, `payment.failed`, `usage.threshold_reached`), registration-time & JIT delivery-time SSRF/DNS-rebinding validation, AES-256-GCM signing secret encryption & grace-window rotation, canonical raw-body `HMAC-SHA256` request signing (`X-MeterFlow-Signature`), split-transaction asynchronous dispatch (`TX1 -> HTTP -> TX2`), 7-attempt exponential backoff + bounded `429 Retry-After`, stale lease reclamation, and audited manual delivery replay.
- **Owned Entities**: `WebhookEndpointEntity`, `WebhookEndpointEventSubscriptionEntity`, `WebhookEndpointSecretEntity`, `WebhookEventEntity`, `WebhookDeliveryEntity`, `WebhookDeliveryAttemptEntity`, `WebhookReplayRecordEntity`.
- **Public Interfaces**: `WebhookQueryApi`, `WebhookEndpointController`, `WebhookDeliveryController`.
- **Events Published**: None.
- **Events Consumed**: `InvoiceFinalizedEvent` (`invoicing::api`), `PaymentFailedEvent` (`payments::api`), `BudgetThresholdReachedEvent` (`livespend::api`).
- **Dependencies**: `shared::{api, domain, exception}`, `customer::api`, `invoicing::api`, `payments::api`, `livespend::api`. *(Refined in Phase 11 to connect `livespend::api` cleanly alongside `invoicing::api` and `payments::api` with zero cycles.)*
- **Forbidden Dependencies**: `catalogue`, `metering`, `subscription`, `credits`, `identity`, `notification`, `simulation`, `reporting`.

### 12. `reporting` (Phase 12 Reporting & UI Layer)
- **Responsibilities**: Read-only cross-module financial, customer directory, Customer 360, usage-series, and portal summary queries (`ReportingController`, `ReportingQueryService`, `ReportingJdbcRepository`), plus server-rendered Spring Boot MVC + Thymeleaf Admin Dashboard (`/admin/**`), Customer Portal (`/portal/**`), and browser session auth/context orchestration (`UiAuthController`, `AdminPortalController`, `CustomerPortalController`, `UiSessionContextService`, `UiMvcExceptionHandler`).
- **Owned Entities**: None (executes strictly read-only JDBC projection queries and delegates to upstream `::api` contracts without adding mutable tables or bypassing service validations).
- **Public Interfaces**: `ReportingQueryApi`, `ReportingController`, `UiAuthController`, `AdminPortalController`, `CustomerPortalController`.
- **Events Published / Consumed**: None.
- **Dependencies**: `shared::{api, domain, exception}`, `identity::api` (`UiAuthenticationApi`), `customer::api`, `catalogue::api`, `metering::api`, `subscription::api`, `invoicing::api`, `credits::api`, `livespend::api`, `payments::api`, `notification::api`, `webhook::api`, `simulation::api`.
- **Forbidden Dependencies**: Must never access internal packages (`domain`, `application`, `infrastructure`) of other business modules, and must never re-implement billing, pricing, aggregation, or credit ledger math.
