# Financial Reversal & Refund Record Policy (Phase 8)

## 1. Immutable Compensating Reversals ([CreditReversalAndRefundService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/application/CreditReversalAndRefundService.java))

Original ledger entries and finalized credit notes are never deleted or mutated:

| Reversal Target | Accounting Behavior | Validation & Concurrency Control |
|---|---|---|
| `CREDIT_GRANT` | Reduces unused `remainingAmount`, appends `CREDIT_REVERSED (-amount)`, records `credit_reversals` | Locks `CreditAccount -> CreditGrant`; caps `reversalAmount <= grant.remainingAmount` |
| `CREDIT_APPLICATION` | Restores FEFO `CreditGrant` slices proportionally, decrements `invoice_credit_summaries.applied_credit_total`, appends `CREDIT_REVERSED (+amount)` | Locks `InvoiceCreditSummary -> CreditAccount -> CreditGrant -> CreditApplication`; caps `<= applied - alreadyReversed` |
| `CREDIT_NOTE` | Updates `invoice_credit_summaries` & claws back `GRANT_TO_CREDIT_ACCOUNT` grant balance if unspent; appends `CREDIT_REVERSED` without touching immutable `credit_notes` row | Rejects already-refunded notes or exhausted wallet balances (`422 REVERSAL_LIMIT_EXCEEDED`) |

---

## 2. External Refund Obligations Without Real Payment Execution

- `POST /api/v1/credit-notes/{creditNoteId}/refund-records` permits recording a `RefundRecordEntity (status = RECORDED)` **only** when the finalized credit note uses `settlementType = REFUND_ELIGIBLE` and has zero reversals.
- Emits an audit `CREDIT_REFUNDED` ledger entry (`signedWalletDelta = 0`), transactional `outbox_events` (`refund.recorded`), and unique guard `uq_refund_cn` without invoking any live payment provider.
