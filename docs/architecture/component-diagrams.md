# C4 Component Diagrams & Pricing Class Model

This document details the internal class/component structures for MeterFlow's six core behavioral modules, keeping every diagram strictly synchronized with the proposed `api`, `application`, `domain`, and `infrastructure` package layout.

---

## 1. Metering Module (`com.meterflow.metering`)

```mermaid
flowchart TB
    subgraph METERING["Metering Module"]
        ING_CTRL["UsageIngestionController (api)<br/>Validates envelope <= 1,000 events<br/>Enforces auth/tenant scope"]
        MET_CTRL["MetricCatalogueController (api)<br/>CRUD for MetricDefinition & Filters"]
        ING_SVC["BatchIngestionService (application)<br/>Canonical SHA-256 payload hashing<br/>Triggers partial-accept persistence"]
        BATCH_REPO["JdbcBatchUsageRepository (infrastructure)<br/>Multi-row INSERT ON CONFLICT DO NOTHING<br/>Writes chunked OutboxEvent in 1 TX"]
        OUTBOX_PROC["OutboxUsageProcessor (application)<br/>Consumes outbox batches<br/>Evaluates filters & routes on-time vs late"]
        FILTER_EVAL["DynamicMetricFilterEvaluator (domain)<br/>Evaluates Region / Endpoint / JSONB predicates"]
        AGG_SVC["UsageAggregationService (application)<br/>SUM, COUNT, MAX, UNIQUE_COUNT, LATEST_VALUE<br/>Updates usage_aggregations & distinct sets"]
        LATE_SVC["LateEventClassifier (domain)<br/>Checks period close vs 72h grace window<br/>Creates UsageAdjustment or EXPIRED_BEYOND_GRACE"]
    end

    DB[("PostgreSQL<br/>usage_events, outbox_events,<br/>metric_definitions, usage_aggregations,<br/>usage_adjustments")]
    CUST_API["customer.api<br/>CustomerLookupApi"]
    INVOICING_LISTENER["invoicing<br/>UsageAggregatedEvent Listener"]

    ING_CTRL --> ING_SVC
    MET_CTRL --> AGG_SVC
    ING_SVC --> CUST_API
    ING_SVC --> BATCH_REPO
    BATCH_REPO --> DB
    OUTBOX_PROC --> DB
    OUTBOX_PROC --> FILTER_EVAL
    OUTBOX_PROC --> LATE_SVC
    LATE_SVC --> AGG_SVC
    AGG_SVC --> DB
    AGG_SVC -. "UsageAggregatedEvent" .-> INVOICING_LISTENER
```

---

## 2. Catalogue and Pricing Engine (`com.meterflow.catalogue`)

### Component Diagram

```mermaid
flowchart TB
    subgraph CATALOGUE["Catalogue and Pricing Module"]
        PLAN_CTRL["PricingPlanController (api)<br/>Manages plans, drafts, and immutable publish"]
        PLAN_SVC["PricingPlanVersionService (application)<br/>Enforces immutability once PUBLISHED<br/>Validates currency & tier contiguity"]
        ENGINE_API["PricingEngineApi (api)<br/>Public evaluation contract for Invoicing,<br/>LiveSpend, Proration, and Simulation"]
        ENGINE["PricingEngine (domain)<br/>Builds Composite tree from PlanVersion<br/>Invokes calculators & MinimumCommitment"]
        REGISTRY["ChargeCalculatorRegistry (domain)<br/>Spring DI map: chargeType -> ChargeCalculator<br/>Zero code change to add new types"]
        TEMPLATE["AbstractChargeCalculator (domain)<br/>Template Method: Currency check -> FreeAllowance<br/>-> Strategy calc -> DECIMAL128 -> HALF_EVEN round"]
        STRATEGIES["Built-in & Custom Calculators (domain)<br/>FlatFee, PerUnit, GraduatedTier,<br/>VolumeTier, Package, PerSeat, + Custom Extensions"]
        VISITOR["ChargeExplanationVisitor (domain)<br/>Produces step-by-step JSON breakdown<br/>for 1-call Invoice Explanation (QA5)"]
    end

    PLAN_CTRL --> PLAN_SVC
    ENGINE_API --> ENGINE
    ENGINE --> REGISTRY
    REGISTRY --> TEMPLATE
    TEMPLATE --> STRATEGIES
    ENGINE --> VISITOR
```

### Pricing Engine UML Class Diagram (Section 11 Requirement)

```mermaid
classDiagram
    class PricingEngine {
        -ChargeCalculatorRegistry registry
        +evaluate(PricingContext context) PricingEvaluationResult
    }

    class ChargeCalculatorRegistry {
        -Map~String, ChargeCalculator~ calculators
        +ChargeCalculatorRegistry(List~ChargeCalculator~ beans)
        +getCalculator(String chargeType) ChargeCalculator
        +supports(String chargeType) boolean
    }

    class ChargeCalculator {
        <<interface>>
        +supportedChargeType() String
        +calculate(ChargeContext context) ChargeResult
    }

    class AbstractChargeCalculator {
        <<abstract>>
        +calculate(ChargeContext context) final ChargeResult
        #validateCurrency(ChargeContext context) void
        #deductFreeAllowance(BigDecimal rawQty, BigDecimal freeAllowance) BigDecimal
        #computeGrossAmount(ChargeContext context, BigDecimal billableQty) BigDecimal
        #roundToCurrency(BigDecimal rawAmount, CurrencyCode currency) Money
    }

    class FlatFeeChargeCalculator
    class PerUnitChargeCalculator
    class GraduatedTierChargeCalculator
    class VolumeTierChargeCalculator
    class PackageChargeCalculator
    class PerSeatChargeCalculator
    class CustomInstructorChargeCalculator {
        <<Extension Example>>
        +supportedChargeType() String
    }

    class PricingPlanVersion {
        +UUID id
        +UUID pricingPlanId
        +int versionNumber
        +PlanVersionStatus status
        +CurrencyCode currency
        +List~ChargeDefinition~ chargeDefinitions
        +MinimumCommitment minimumCommitment
        +assertModifiable() void
    }

    class ChargeDefinition {
        +UUID id
        +String chargeType
        +String metricCode
        +FreeAllowance freeAllowance
        +ChargeConfiguration configuration
        +List~PricingTier~ tiers
        +boolean proratable
    }

    class PricingTier {
        +int tierIndex
        +BigDecimal lowerBound
        +BigDecimal upperBound
        +BigDecimal unitPrice
        +BigDecimal flatFee
    }

    class ChargeContext {
        +CurrencyCode currency
        +ChargeDefinition chargeDefinition
        +BigDecimal rawQuantity
        +int seatCount
        +BigDecimal prorationFactor
        +Map~String, Object~ customAttributes
    }

    class ChargeResult {
        +UUID chargeDefinitionId
        +Money amount
        +BigDecimal rawQuantity
        +BigDecimal freeAllowanceDeducted
        +BigDecimal billableQuantity
        +List~TierLineBreakdown~ tierBreakdowns
    }

    class Money {
        <<Value Object>>
        -BigDecimal amount
        -CurrencyCode currency
        +of(BigDecimal, CurrencyCode) Money
        +add(Money other) Money
        +subtract(Money other) Money
        +multiply(BigDecimal factor) Money
        +roundHalfEven() Money
        +compareTo(Money other) int
    }

    class PricingComponent {
        <<interface>>
        +evaluate(PricingContext ctx) PricingNodeResult
        +accept(PricingBreakdownVisitor visitor) void
    }

    class PlanChargeComposite {
        -List~PricingComponent~ children
        +evaluate(PricingContext ctx) PricingNodeResult
        +accept(PricingBreakdownVisitor visitor) void
    }

    class LeafChargeComponent {
        -ChargeDefinition definition
        -ChargeCalculator calculator
        +evaluate(PricingContext ctx) PricingNodeResult
        +accept(PricingBreakdownVisitor visitor) void
    }

    PricingEngine --> ChargeCalculatorRegistry : looks up strategy
    PricingEngine --> PricingComponent : evaluates composite tree
    PricingComponent <|.. PlanChargeComposite
    PricingComponent <|.. LeafChargeComponent
    PlanChargeComposite o-- PricingComponent
    ChargeCalculatorRegistry o-- ChargeCalculator : indexes by chargeType
    ChargeCalculator <|.. AbstractChargeCalculator
    AbstractChargeCalculator <|-- FlatFeeChargeCalculator
    AbstractChargeCalculator <|-- PerUnitChargeCalculator
    AbstractChargeCalculator <|-- GraduatedTierChargeCalculator
    AbstractChargeCalculator <|-- VolumeTierChargeCalculator
    AbstractChargeCalculator <|-- PackageChargeCalculator
    AbstractChargeCalculator <|-- PerSeatChargeCalculator
    ChargeCalculator <|.. CustomInstructorChargeCalculator : Open/Closed plugin
    PricingPlanVersion o-- ChargeDefinition
    ChargeDefinition o-- PricingTier
    AbstractChargeCalculator ..> ChargeContext : reads
    AbstractChargeCalculator ..> ChargeResult : produces
    ChargeResult --> Money : holds rounded total
```

---

## 3. Subscription Module (`com.meterflow.subscription`)

```mermaid
flowchart TB
    subgraph SUBSCRIPTION["Subscription Module"]
        SUB_CTRL["SubscriptionController (api)<br/>Create, upgrade, downgrade, pause, resume, cancel, migrate"]
        LIFE_SVC["SubscriptionLifecycleService (application)<br/>Enforces valid state transitions & writes SubscriptionHistory"]
        CHANGE_SVC["PlanChangeAndProrationService (application)<br/>Handles immediate vs end-of-period changes"]
        PRO_CALC["ProrationCalculator (domain)<br/>Computes DECIMAL128 remainingSeconds/totalSeconds<br/>Produces old credit + new prorated charge"]
        STATE_MACHINE["SubscriptionStateMachine (domain)<br/>TRIALING, ACTIVE, PAUSED, PAST_DUE, SUSPENDED, CANCELLED, EXPIRED"]
        ROLLOVER_JOB["PeriodRolloverScheduler (infrastructure)<br/>Applies pending EOP changes & trial conversions/expirations"]
        DUNNING_LISTENER["PaymentAndDunningListener (application)<br/>Listens to PaymentSucceeded & DunningEscalated events"]
    end

    CAT_API["catalogue.api<br/>PlanCatalogueQueryApi & PricingEngineApi"]
    MET_API["metering.api<br/>MeteringPeriodWindowApi"]
    DB[("PostgreSQL<br/>subscriptions, subscription_items,<br/>subscription_changes, subscription_periods,<br/>subscription_history")]

    SUB_CTRL --> LIFE_SVC
    SUB_CTRL --> CHANGE_SVC
    LIFE_SVC --> STATE_MACHINE
    CHANGE_SVC --> PRO_CALC
    CHANGE_SVC --> CAT_API
    LIFE_SVC --> MET_API
    ROLLOVER_JOB --> CHANGE_SVC
    DUNNING_LISTENER --> LIFE_SVC
    LIFE_SVC --> DB
    CHANGE_SVC --> DB
```

---

## 4. Invoicing Module (`com.meterflow.invoicing`)

```mermaid
flowchart TB
    subgraph INVOICING["Invoicing Module"]
        BR_CTRL["BillingRunController & InvoiceController (api)<br/>Launch/restart runs, get/explain invoices, issue credit notes"]
        ORCH["BillingRunOrchestrator (application)<br/>Launches Spring Batch job with cutoff_timestamp"]
        PREP["BillingPreparationTasklet (infrastructure)<br/>Snapshots eligible customers into billing_run_customers"]
        PART["CustomerRangePartitioner (infrastructure)<br/>Divides run across N partitions"]
        PROC["InvoiceGenerationProcessor (infrastructure)<br/>Calls PricingEngine, pulls UsageAdjustments & Proration,<br/>computes TaxRule, builds immutable lines & breakdowns"]
        WRITER["InvoicePersistenceWriter (infrastructure)<br/>Enforces unique invoice, calls CreditApplicationApi,<br/>finalizes Invoice & emits InvoiceFinalizedEvent"]
        CN_SVC["CreditNoteService (application)<br/>Issues immutable CreditNotes & InvoiceAdjustments"]
        LIVE_SVC["LiveSpendService (application)<br/>Listens to UsageAggregatedEvent -> recomputes estimate<br/>Writes Redis & evaluates 50/80/100% budget alerts"]
    end

    BATCH_DB[("PostgreSQL<br/>billing_runs, billing_run_customers,<br/>invoices, invoice_lines, credit_notes,<br/>budget_threshold_alerts, BATCH_*")]
    REDIS[("Redis<br/>meterflow:live-spend:*")]
    PAY_API["payments.api<br/>CreditApplicationApi & PaymentCollectionApi"]

    BR_CTRL --> ORCH
    BR_CTRL --> CN_SVC
    BR_CTRL --> LIVE_SVC
    ORCH --> PREP --> PART --> PROC --> WRITER
    WRITER --> PAY_API
    WRITER --> BATCH_DB
    CN_SVC --> PAY_API
    CN_SVC --> BATCH_DB
    LIVE_SVC --> REDIS
    LIVE_SVC --> BATCH_DB
```

---

## 5. Payments and Dunning Module (`com.meterflow.payments`)

```mermaid
flowchart TB
    subgraph PAYMENTS["Payments and Dunning Module"]
        PAY_CTRL["PaymentAndCreditController (api)<br/>Top-up credits, manual invoice pay, inspect dunning"]
        CREDIT_SVC["CreditLedgerService (application)<br/>Implements CreditApplicationApi<br/>Optimistic locked CreditAccount + append-only ledger"]
        COLL_SVC["PaymentCollectionService (application)<br/>Executes PaymentAttempt via PaymentProviderGateway"]
        DUN_SVC["DunningOrchestrator (application)<br/>Manages Day 1 / Day 3 / Day 7 PaymentRetry schedule"]
        POLLER["DunningRetryScheduler (infrastructure)<br/>@Scheduled FOR UPDATE SKIP LOCKED poller"]
        GATEWAY["PaymentProviderGateway (domain)<br/>Interface implemented by MockPaymentProvider"]
    end

    MOCK["MockPaymentProvider (infrastructure)<br/>Deterministic success/failure simulator"]
    CUST_API["customer.api<br/>CustomerStatusApi (Suspend/Reactivate)"]
    DB[("PostgreSQL<br/>credit_accounts, credit_transactions,<br/>payments, payment_attempts,<br/>dunning_records, payment_retries")]

    PAY_CTRL --> CREDIT_SVC
    PAY_CTRL --> COLL_SVC
    COLL_SVC --> GATEWAY --> MOCK
    COLL_SVC --> DUN_SVC
    POLLER --> DUN_SVC
    DUN_SVC --> CUST_API
    CREDIT_SVC --> DB
    COLL_SVC --> DB
    DUN_SVC --> DB
```

---

## 6. Webhooks Module (`com.meterflow.webhook`)

```mermaid
flowchart TB
    subgraph WEBHOOK["Webhooks Module"]
        WH_CTRL["WebhookController (api)<br/>Register endpoints, inspect deliveries/attempts, manual replay"]
        WH_LISTENER["BillingWebhookEventListener (application)<br/>Listens to InvoiceFinalized, PaymentFailed, UsageThresholdReached<br/>Creates idempotent WebhookEvent & WebhookDelivery"]
        WH_SVC["WebhookDeliveryService (application)<br/>Claims due deliveries, orchestrates HTTP call outside DB TX,<br/>computes exponential backoff or DEAD_LETTER"]
        SIGNER["HmacSha256Signer (domain)<br/>Decrypts endpoint secret & signs t=epoch,v1=hmac"]
        POLLER["WebhookDeliveryWorker (infrastructure)<br/>@Scheduled worker + HttpClient with strict timeouts"]
    end

    DB[("PostgreSQL<br/>webhook_endpoints, webhook_events,<br/>webhook_deliveries, webhook_attempts")]
    TARGET["Customer HTTPS Endpoint"]

    WH_CTRL --> WH_SVC
    WH_LISTENER --> DB
    POLLER --> WH_SVC
    WH_SVC --> SIGNER
    POLLER -- "HTTPS POST (No DB TX held)" --> TARGET
    WH_SVC --> DB
```
