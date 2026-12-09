# MeterFlow — Payments and Dunning Architecture

## 1. Module Responsibility & Boundaries

`com.meterflow.payments` owns invoice collection after finalization, deterministic local gateway abstraction (`PaymentProvider` / `MockPaymentProvider`), append-only attempt logging (`payment_attempts`), automated Day 1 / Day 3 / Day 7 retry scheduling (`dunning_records` / `payment_retries`), operational invoice settlement status tracking (`invoice_payment_statuses`), and customer payment standing (`customer_payment_accounts`).

It explicitly **does not own**:
- Prepaid credit ledgers or credit-note accounting (`com.meterflow.credits`)
- Usage ingestion or aggregation (`com.meterflow.metering`)
- Pricing evaluation (`com.meterflow.catalogue`)
- Subscription billing cycles (`com.meterflow.subscription`)
- Invoice tax calculation or immutable document generation (`com.meterflow.invoicing`)
- Outbound HMAC webhook delivery (`com.meterflow.webhook`, deferred to Phase 11)

---

## 2. Acyclic Spring Modulith Dependency Graph

```mermaid
flowchart LR
    SHARED["shared (Domain, API, Outbox, Clock)"]
    CUSTOMER["customer::api (Tenant RBAC & Org Lookup)"]
    SUBSCRIPTION["subscription::api (Query & Dunning State API)"]
    INVOICING["invoicing::api (InvoiceQueryApi & InvoiceFinalizedEvent)"]
    CREDITS["credits::api (CreditQueryApi & Credit Events)"]
    PAYMENTS["payments (Payment, Dunning, Standing)"]
    NOTIFICATION["notification (In-App Deduplicated Alerts)"]

    PAYMENTS --> SHARED
    PAYMENTS --> CUSTOMER
    PAYMENTS --> SUBSCRIPTION
    PAYMENTS --> INVOICING
    PAYMENTS --> CREDITS
    NOTIFICATION -. "Domain Events (@ApplicationModuleListener)" .-> PAYMENTS
```

- Removing unused legacy `"payments::api"` placeholders from [invoicing/package-info.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/package-info.java) and [subscription/package-info.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/package-info.java) keeps the 14-module graph 100% acyclic while letting `payments` resolve payable balances via `InvoiceQueryApi` and `CreditQueryApi`, drive subscription dunning transitions via [SubscriptionDunningApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/api/SubscriptionDunningApi.java), and emit events upward to `notification`, `webhook`, and `reporting`.

---

## 3. Split-Transaction Gateway Boundary (No Held DB Locks)

```mermaid
sequenceDiagram
    autonumber
    participant Client as Portal / Event / Dunning Poller
    participant Exec as PaymentExecutionService
    participant TX1 as PaymentTransactionHelper (TX1 REQUIRES_NEW)
    participant PG as PostgreSQL
    participant GW as PaymentProvider (No DB TX)
    participant TX2 as PaymentTransactionHelper (TX2 REQUIRES_NEW)

    Client->>Exec: initiateInvoicePayment / retry
    Exec->>TX1: prepareNewPaymentAttempt / claimRetry
    TX1->>PG: Lock invoice_payment_statuses & insert PROCESSING payment + INITIATED attempt
    TX1-->>Exec: Commit & release DB connections/locks
    Exec->>GW: charge(ProviderChargeCommand)
    GW-->>Exec: ProviderChargeResult
    Exec->>TX2: completePreparedAttempt / completeClaimedDunningRetry
    TX2->>PG: Update Payment, Attempt, InvoiceStatus, Dunning/Retries, Account, Subscription, Outbox
    TX2-->>Client: PaymentResponse / Outcome
```

No Hibernate session, JDBC connection, or PostgreSQL row lock is held while invoking `PaymentProvider.charge(...)`, verified deterministically in `PaymentsAndDunningWorkflowTest` (`!TransactionSynchronizationManager.isActualTransactionActive()`).
