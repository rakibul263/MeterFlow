# Credit Balance Calculation & Ledger Reconciliation (Phase 8)

## 1. Authoritative Balance Formula ([CreditBalanceBreakdown.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/domain/CreditBalanceBreakdown.java))

Customer spendable credit balances are scoped strictly to `(organizationId, customerId, currency)` (`BDT` and `USD` accounts stay separate without FX conversion). At every commit:

$$\text{availableBalance} = \text{grantedTotal} + \text{purchasedTotal} + \text{adjustedTotal} + \text{reversedTotal} - \text{appliedTotal} - \text{expiredTotal}$$

Where:
- `grantedTotal` sums positive grants (`CREDIT_GRANTED` and wallet-granting `CREDIT_NOTE_ISSUED`).
- `purchasedTotal` sums confirmed prepaid funding (`CREDIT_PURCHASED`).
- `appliedTotal` sums magnitudes applied against invoices (`CREDIT_APPLIED`).
- `expiredTotal` sums expired remaining grant amounts (`CREDIT_EXPIRED`).
- `adjustedTotal` & `reversedTotal` capture signed compensating adjustments and reversals (`CREDIT_ADJUSTED`, `CREDIT_REVERSED`).

---

## 2. Projection Sync & Full Reconciliation

- [CreditAccountEntity.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/infrastructure/persistence/CreditAccountEntity.java) updates `available_balance_amount` and component accumulators inside the exact PostgreSQL transaction writing `credit_ledger_entries`.
- `POST /api/v1/customers/{customerId}/credits/reconcile?currency=...` invokes [CreditAccountAndGrantService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/application/CreditAccountAndGrantService.java) to lock the account row, replay every historical entry sequentially via `CreditLedgerCalculator.computeFromEntries`, verify running balance never drops below `0`, and verify exact paisa/cent equality (recording `meterflow.credits.ledger.reconciliation_mismatches` if any variance is detected).
