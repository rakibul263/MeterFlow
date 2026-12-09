# Credit Notes, Approval Lifecycle & Tax Treatment (Phase 8)

## 1. Credit Note Lifecycle & Immutability ([CreditNoteStateMachine.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/domain/CreditNoteStateMachine.java))

```mermaid
stateDiagram-v2
    [*] --> DRAFT : Created from /credit-notes
    DRAFT --> PENDING_APPROVAL : Submit for approval
    DRAFT --> APPROVED : Direct admin approve
    PENDING_APPROVAL --> APPROVED : Approve
    APPROVED --> FINALIZED : Assign CN-YYYY-000001 & settle
    DRAFT --> VOIDED : Void
    PENDING_APPROVAL --> VOIDED : Void
    APPROVED --> VOIDED : Void
    FINALIZED --> [*] : IMMUTABLE (DB trigger + state machine)
    VOIDED --> [*]
```

- Concurrency-safe yearly sequential numbers (`CN-YYYY-000001`) are allocated atomically upon `FINALIZED` via [JdbcCreditNoteNumberAllocator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/infrastructure/persistence/JdbcCreditNoteNumberAllocator.java) (`credit_note_sequences`).
- PostgreSQL triggers `trg_credit_notes_immutable_finalized` and `trg_credit_note_lines_immutable_finalized` abort any post-finalization `UPDATE`, `INSERT`, or `DELETE` without altering the referenced historical `invoices` row.

---

## 2. Explicit Settlement Modes & Tax Preservation

To avoid silently treating every invoice reduction as wallet credit ([CreditNoteService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/application/CreditNoteService.java)):

| `CreditNoteSettlementType` | Financial Effect on Finalization | Wallet Balance Delta |
|---|---|---|
| `REDUCE_INVOICE_RECEIVABLE` | Reduces unpaid receivable (`receivable_reduction_cn_total`) + `CREDIT_NOTE_APPLIED` ledger entry | `0.00` (distinct from prepaid credit) |
| `GRANT_TO_CREDIT_ACCOUNT` | Creates a non-expiring `CREDIT_NOTE_CREDIT` grant on customer's wallet + `CREDIT_NOTE_ISSUED` entry | `+totalAmount` |
| `REFUND_ELIGIBLE` | Enables Phase 8 external `RefundRecord` creation + `CREDIT_NOTE_ISSUED` journal entry | `0.00` |

- **Tax Preservation ([CreditNoteCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/domain/CreditNoteCalculator.java))**: Computes proportional historical tax from the original invoice's `InvoiceTaxLineResponse` rate snapshots (`EXCLUSIVE` / `INCLUSIVE`, `DECIMAL128 -> HALF_EVEN` scale 2) without double-taxing, capping cumulative non-voided credit notes strictly within remaining invoice subtotal, tax total, and grand total (`chk_ics_cn_*_cap`).
