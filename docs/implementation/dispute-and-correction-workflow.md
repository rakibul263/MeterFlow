# Billing Dispute & Financial Correction Workflow (Phase 8)

## 1. Dispute Lifecycle ([DisputeStateMachine.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/domain/DisputeStateMachine.java))

```mermaid
stateDiagram-v2
    [*] --> OPEN : POST /invoices/{id}/disputes
    OPEN --> UNDER_REVIEW : Assign reviewer
    OPEN --> NEEDS_INFORMATION : Request evidence
    UNDER_REVIEW --> NEEDS_INFORMATION : Request evidence
    NEEDS_INFORMATION --> UNDER_REVIEW : Customer responds
    OPEN --> RESOLVED : Admin resolves
    UNDER_REVIEW --> RESOLVED : Admin resolves
    NEEDS_INFORMATION --> RESOLVED : Admin resolves
    OPEN --> REJECTED : Admin rejects
    UNDER_REVIEW --> REJECTED : Admin rejects
    NEEDS_INFORMATION --> REJECTED : Admin rejects
    RESOLVED --> CLOSED : Close
    REJECTED --> CLOSED : Close
```

- Every transition appends an immutable row to `dispute_history` recording `fromStatus`, `toStatus`, `actorIdentity`, `reason`, and metadata.
- Submitting a dispute **never** automatically creates a credit note; financial adjustments require explicit correction review and approval.

---

## 2. Two-Stage Correction Request Approval & Concurrency Lock ([DisputeAndCorrectionService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/application/DisputeAndCorrectionService.java))

1. **Creation (`PENDING_REVIEW`)**: Validates invoice ownership, proposed amounts, and remaining correctable headroom. Enforces partial unique index `uq_corr_active_invoice_scope (invoice_id, target_line_scope) WHERE status IN ('PENDING_REVIEW', 'APPROVED')` to block simultaneous conflicting requests targeting the same invoice line (`409 DUPLICATE_ACTIVE_CORRECTION`).
2. **Approval / Rejection**: Authorized `BILLING_MANAGE` actors append immutable `correction_approvals` audit decisions.
3. **Execution (`EXECUTED`)**: Atomically generates and finalizes an associated `CreditNote` (`uq_cn_corr_req`), emitting `CreditNoteFinalizedEvent` and an `outbox_events` entry (`correction.executed`).
