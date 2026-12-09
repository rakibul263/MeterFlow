# Append-Only Credit Ledger Design (Phase 8)

## 1. Sign Convention & Ledger Transaction Types ([CreditLedgerCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/domain/CreditLedgerCalculator.java))

Every entry inside `credit_ledger_entries` records a strictly positive magnitude (`amount > 0`) alongside an explicit `signedWalletDelta` determining how customer spendable credit changes:

| Transaction Type | Effect on Wallet (`signedWalletDelta`) | Semantic Role |
|---|---|---|
| `CREDIT_GRANTED` | `+amount` | Administrative promotional, compensation, manual, or generic credit grant |
| `CREDIT_PURCHASED` | `+amount` | Externally confirmed prepaid funding (`fundingConfirmed = true` & reference required) |
| `CREDIT_APPLIED` | `-amount` | Atomic deduction applied toward a `FINALIZED` invoice's payable balance |
| `CREDIT_EXPIRED` | `-amount` | Expiration of remaining balance from an expiring grant |
| `CREDIT_ADJUSTED` | `+amount` / `-amount` | Authorized administrative balance correction (`INCREASE` / `DECREASE`) |
| `CREDIT_REVERSED` | `-amount` / `+amount` / `0` | Compensating reversal (`-` reversing grant/wallet note; `+` reversing invoice application) |
| `CREDIT_NOTE_ISSUED` | `+amount` or `0.00` | `+amount` when `GRANT_TO_CREDIT_ACCOUNT`; `0.00` audit journal for `REFUND_ELIGIBLE` |
| `CREDIT_NOTE_APPLIED` | `0.00` | Audit journal recording `REDUCE_INVOICE_RECEIVABLE` without inflating wallet balance |
| `CREDIT_REFUNDED` | `0.00` | Audit journal recording creation of external `RefundRecord` from `REFUND_ELIGIBLE` note |

---

## 2. Database-Enforced Immutability ([V8__init_credits_and_corrections.sql](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/db/migration/V8__init_credits_and_corrections.sql))

- PostgreSQL trigger `trg_credit_ledger_immutable` (`fn_prevent_immutable_credit_ledger_mutation`) aborts any `UPDATE` or `DELETE` targeting `credit_ledger_entries`.
- Partial unique index `uq_cle_acct_idem (credit_account_id, idempotency_key) WHERE idempotency_key IS NOT NULL` prevents duplicate ledger emissions alongside [CommandIdempotencyApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/api/CommandIdempotencyApi.java).
- Errors are corrected strictly via compensating `CREDIT_REVERSED` / `CREDIT_ADJUSTED` ledger entries linking `reversal_of_entry_id`.
