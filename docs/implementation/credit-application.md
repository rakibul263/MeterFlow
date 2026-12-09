# Credit Application to Finalized Invoices (Phase 8)

## 1. Workflow & Deadlock-Free Concurrency ([CreditApplicationService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/application/CreditApplicationService.java))

1. **Idempotency Wrapper**: Executes inside `CommandIdempotencyApi` (`INVOICE_CREDIT_APPLY:<invoiceId>`), replaying identical retries without double application.
2. **Invoice Eligibility Check**: Verifies via `InvoiceQueryApi` that the invoice belongs to the tenant organization and is in `FINALIZED` state.
3. **Deterministic Pessimistic Lock Ordering**: Acquires PostgreSQL row locks strictly in sequence:
   `InvoiceCreditSummaryEntity` (`invoice_credit_summaries`) -> `CreditAccountEntity` (`credit_accounts`) -> `CreditGrantEntity` (`credit_grants`).
4. **Pre-Allocation Due Expiration**: Expires any past-due grants on the locked account immediately so expired balances cannot be spent even before background scheduler ticks.
5. **FEFO Allocation & Limit Enforcement**: Allocates `requestedAmount` (or `min(availableBalance, remainingOutstanding)` if omitted) up to `remainingOutstandingAmount`, updates FEFO grants, creates immutable `credit_applications`, `credit_application_allocations`, and `CREDIT_APPLIED` ledger entry, and increments `invoice_credit_summaries.applied_credit_total` guarded by PostgreSQL constraint `chk_ics_app_cap`.

```mermaid
flowchart LR
    REQ["POST /invoices/{id}/credits/apply"] --> LOCK1["Lock invoice_credit_summaries"]
    LOCK1 --> LOCK2["Lock credit_accounts"]
    LOCK2 --> EXP["Expire any due grants"]
    EXP --> FEFO["Allocate non-expired grants (FEFO)"]
    FEFO --> PERSIST["Write ledger entry + allocations + summary"]
```

- Original rows in `invoices` remain 100% immutable (`0` SQL `UPDATE`s touching Phase 7 `invoices`).
