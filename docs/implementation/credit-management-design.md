# Credits and Corrections Architecture Design (Phase 8)

## 1. Spring Modulith Module Boundary

Phase 8 implements the **Credits and Corrections** subsystem inside a dedicated 13th Spring Modulith application module: **`com.meterflow.credits`** ([package-info.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/package-info.java)).

### Allowed Cross-Module Dependencies
- `shared::api`, `shared::domain` (`Money`, `CurrencyCode`), `shared::exception`
- `customer::api` (`OrganizationAccessApi` for multi-tenant RBAC)
- `metering::api` (`UsageAggregationQueryApi`, `MetricCatalogueApi`, `UsageAggregatedEvent`)
- `catalogue::api` (`PlanCatalogueQueryApi`, `PricingEngineApi`)
- `subscription::api` (`SubscriptionQueryApi`)
- `invoicing::api` (`InvoiceQueryApi`, `InvoiceResponse`, `InvoiceTraceResponse`)

`com.meterflow.credits.domain` has zero dependencies on Spring Web, Servlet APIs, JPA, Spring Data, or internal persistence/application layers, enforced continuously by [ArchitectureRulesTest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/ArchitectureRulesTest.java) and [ModularityTests.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/ModularityTests.java).

```mermaid
flowchart TB
    CTRL["Controllers (api)"] --> APP["Credit, Note, Dispute & Late-Adjustment Services (application)"]
    APP --> DOM["Pure Domain Calculators & State Machines (domain)"]
    APP --> PERS["PostgreSQL JPA & Lock Helpers (infrastructure.persistence)"]
    APP --> INV["invoicing::api (InvoiceQueryApi)"]
    APP --> CAT["catalogue::api (PricingEngineApi & PlanCatalogueQueryApi)"]
    APP --> MET["metering::api (UsageAggregationQueryApi)"]
    APP --> OUT["shared::api (OutboxWriter, AuditRecorder, CommandIdempotencyApi)"]
```

---

## 2. Database Ownership ([V8__init_credits_and_corrections.sql](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/db/migration/V8__init_credits_and_corrections.sql))

| Table | Purpose & Storage Guardrails |
|---|---|
| `credit_accounts` | Currency-scoped customer credit wallets (`BDT`, `USD`), `UNIQUE(organization_id, customer_id, currency)`, `CHECK(available_balance_amount >= 0)` |
| `credit_ledger_entries` | Immutable append-only journal guarded by `trg_credit_ledger_immutable`, `CHECK(amount > 0)`, `CHECK(balance_after >= 0)` |
| `credit_grants` | FEFO-ordered grants & externally confirmed funding records with optional `expires_at` |
| `credit_expirations` | Idempotent once-per-grant expiration audit (`uq_ce_grant`) |
| `invoice_credit_summaries` | Pessimistically lockable per-invoice financial cap guard (`chk_ics_cn_sub_cap`, `chk_ics_cn_tax_cap`, `chk_ics_cn_tot_cap`, `chk_ics_app_cap`) |
| `credit_applications` & `credit_application_allocations` | Traceable invoice applications & FEFO grant slice allocations |
| `credit_note_sequences`, `credit_notes`, `credit_note_lines` | Numbered invoice correction documents guarded by `trg_credit_notes_immutable_finalized` |
| `disputes`, `dispute_history`, `correction_requests`, `correction_approvals` | Multi-step dispute audit trail & active-line exclusive correction approval workflow (`uq_corr_active_invoice_scope`) |
| `credit_reversals`, `refund_records`, `late_event_adjustments` | Compensating reversals, external refund obligations, and idempotent 72h late-event adjustments (`uq_late_adj_invoice_sig`) |

---

## 3. Deviations from Phase 0 & Out-of-Scope Boundaries

- **Dedicated `credits` Module vs `payments`/`invoicing` Split**: Phase 0 sketched `credit_accounts` inside `payments` and `credit_notes`/`invoice_adjustments` inside `invoicing`. Because Phase 7 already declares `invoicing -> payments::api` and Phase 8 depends upward on `invoicing::api`, housing Phase 8 inside **`com.meterflow.credits`** preserves an acyclic dependency graph and isolates payment execution/dunning (`payments`, Phase 10).
- **Immutable `invoices` + Separate `invoice_credit_summaries`**: Because Phase 7 triggers abort any update to `FINALIZED` `invoices` rows, credit applications and credit notes leave `invoices` untouched and maintain concurrency-locked balances inside `invoice_credit_summaries`.
- **Explicitly Deferred**: Payment gateway collection, dunning retries, webhook delivery workers, live spend portal UI, and accounting/ERP exports stay excluded from Phase 8.
