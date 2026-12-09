# Billing Engine & Invoice Management Architecture (Phase 7)

## 1. Spring Modulith Boundary & Design Alignment

Phase 7 implements the **Billing Engine & Invoice Management** subsystem strictly inside the existing **`com.meterflow.invoicing`** Spring Modulith module ([package-info.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/package-info.java)).

### Permitted Cross-Module Dependencies

- `shared::api`, `shared::domain` (`Money`, `CurrencyCode`), `shared::exception`
- `customer::api` (`OrganizationAccessApi` for multi-tenant RBAC)
- `catalogue::api` (`PlanCatalogueQueryApi`, `PricingEngineApi`)
- `metering::api` (`UsageAggregationQueryApi`, `MetricCatalogueApi`)
- `subscription::api` (`SubscriptionQueryApi`, `BillableSubscriptionPeriod`, `ProrationAdjustmentResponse`)
- `payments::api` (future Phase 8/10 credit application & settlement hooks; unused at runtime in Phase 7)

The pure domain layer (`com.meterflow.invoicing.domain`) has zero dependencies on Spring Web/MVC, Servlet APIs, JPA, Spring Data, Spring Batch infrastructure, or internal application/persistence packages, enforced continuously by [ArchitectureRulesTest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/ArchitectureRulesTest.java) and [ModularityTests.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/ModularityTests.java).

```mermaid
flowchart TB
    API["BillingRunController / InvoiceController / TaxRuleController (api)"]
    RUN_SVC["BillingRunService + BillingRunPersistenceHelper"]
    BATCH["Spring Batch 6 (billingRunJob: Prepare -> PartitionedWorker -> Complete)"]
    COORD["SubscriptionPeriodBillingCoordinator"]
    DRAFT["InvoiceDraftCalculator (Builder) + TaxCalculator + InvoiceTraceVisitor"]
    FIN["InvoiceFinalizer + JdbcInvoiceNumberAllocator"]
    SUB["subscription::api (SubscriptionQueryApi)"]
    CAT["catalogue::api (PricingEngineApi, PlanCatalogueQueryApi)"]
    MET["metering::api (UsageAggregationQueryApi, MetricCatalogueApi)"]
    OUTBOX["shared::api (OutboxWriter) & ApplicationEventPublisher"]

    API --> RUN_SVC --> BATCH --> COORD
    COORD --> SUB
    COORD --> CAT
    COORD --> MET
    COORD --> DRAFT
    COORD --> FIN
    API --> FIN --> OUTBOX
```

---

## 2. Database Ownership ([V7__init_billing_and_invoicing.sql](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/db/migration/V7__init_billing_and_invoicing.sql))

| Artifact | Purpose & Integrity Guarantees |
|---|---|
| `BATCH_*` & `BATCH_*_SEQ` | Standard Spring Batch 6 PostgreSQL metadata registry preserving job instances, executions, params, and step contexts |
| `tax_rules` | Organization-scoped effective-dated VAT/GST/Sales Tax rules (`uq_tax_rule_org_code_from`, `rate_percent in [0, 100]`) |
| `invoice_sequences` | Concurrency-safe yearly per-organization sequential counter (`INSERT ... ON CONFLICT DO UPDATE ... RETURNING`) |
| `billing_runs` & `billing_run_items` | Run metadata, idempotency guard (`uq_billing_run_idem`), disjoint partition index (`idx_billing_run_items_part`), `uq_billing_run_item_sub_period` |
| `invoices` | Authoritative invoice header with `uq_invoice_active_sub_period`, `uq_invoice_org_number`, `chk_inv_totals_identity`, and DB immutability trigger |
| `invoice_lines` & `invoice_tax_lines` | Traceable component/usage/proration lines and frozen tax rate snapshots guarded by child immutability triggers |
| `invoice_proration_consumptions` | Primary key `proration_adjustment_id` preventing duplicate attachment across concurrent or retried invoices |
| `invoice_history` | Append-only audit trail including `REQUIRES_NEW` `OPERATION_FAILED` forensic entries |

---

## 3. Deviations from Phase 0 & Out-of-Scope Boundaries

- **Tax Rule Scope Placement**: Phase 0 sketched `tax_rules` under `catalogue` or shared; Phase 7 houses `tax_rules` inside `invoicing` so Phase 5 (`catalogue`) stays purely tax-free (`TaxRuleEntity`, `TaxCalculator`) and invoicing owns the complete tax snapshot boundary without upstream cycles.
- **Organization-Scoped Customer Retrieval**: Phase 2–6 model tenant organizations (`OrganizationAccessApi`) without a separate `customer_users` login table, so `/api/v1/invoices` authorizes `ORG_READ` with `customerId` filtering cleanly inside the caller's verified organization (`BILLING_MANAGE` restricted to `OWNER` & `BILLING_ADMIN`).
- **Explicitly Deferred to Phases 8–10**: Prepaid credit application, `CreditNote`, `InvoiceAdjustment`, payment retries, `settlement_status` tracking, dunning automation, webhooks, live spend dashboard, and simulation stay excluded from Phase 7.
