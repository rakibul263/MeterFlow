# MeterFlow — Payment and Dunning Domain Model

## 1. Domain Entities & Aggregates (`com.meterflow.payments`)

| Entity | Table | Role & Invariants |
|---|---|---|
| `PaymentEntity` | `payments` | Financial collection record (`PENDING -> PROCESSING -> SUCCEEDED \| FAILED \| CANCELLED \| REQUIRES_REVIEW`), optimistic `@Version`, unique active in-flight guard per invoice (`uq_payments_one_inflight_invoice`), unique idempotency key per organization. |
| `PaymentAttemptEntity` | `payment_attempts` | Append-only gateway invocation log (`attempt_number >= 1` sequential per payment, sanitized `provider_metadata`, never overwritten on retries). |
| `InvoicePaymentStatusEntity` | `invoice_payment_statuses` | Operational receivable projection synced with Phase 7 finalized totals and Phase 8 applied credits / credit notes (`UNPAID`, `PARTIALLY_PAID`, `PAID`, `PAST_DUE`, `SUSPENDED`, `SETTLED_BY_CREDITS`, `NOT_REQUIRED`). |
| `DunningRecordEntity` | `dunning_records` | Overdue invoice dunning state tracker (`PAST_DUE -> RETRYING -> SUSPENDED \| RECOVERED \| WRITTEN_OFF`) with single-active-dunning constraint per invoice (`uq_dunning_active_invoice`). |
| `PaymentRetryEntity` | `payment_retries` | Durable Day 1 / Day 3 / Day 7 retry queue rows (`SCHEDULED -> CLAIMED -> EXECUTED \| CANCELLED \| SKIPPED`). |
| `DunningHistoryEntity` | `dunning_history` | Immutable audit log of every dunning schedule, claim, failure, escalation, write-off, and recovery transition. |
| `CustomerPaymentAccountEntity` | `customer_payment_accounts` | Per-`(organization_id, customer_id)` standing (`ACTIVE`, `PAST_DUE`, `SUSPENDED`), `active_dunning_count`, and `manual_suspension_hold`. |
| `CustomerPaymentStatusHistoryEntity` | `customer_payment_status_history` | Immutable transition log recording every customer standing change and trigger source. |

## 2. Pure Domain Evaluators (`com.meterflow.payments.domain`)

- [PaymentStateMachine.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/domain/PaymentStateMachine.java) — Prevents terminal regressions (`SUCCEEDED`, `CANCELLED`).
- [DunningStateMachine.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/domain/DunningStateMachine.java) — Enforces `PAST_DUE <-> RETRYING -> SUSPENDED -> RECOVERED / WRITTEN_OFF`.
- [DunningSchedulePolicy.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/domain/DunningSchedulePolicy.java) — Deterministic UTC offset calculations (`+1d`, `+3d`, `+7d`).
- [InvoicePayableCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/domain/InvoicePayableCalculator.java) — Scale-`2` `HALF_EVEN` arithmetic over `BDT` / `USD`, partial-payment validation, and overpayment prevention.
- [AccountStandingEvaluator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/domain/AccountStandingEvaluator.java) — Conservative multi-invoice reactivation eligibility evaluator.
- [TokenSanitizer.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/domain/TokenSanitizer.java) — Masks raw tokens (`tok_****5678`) and redacts sensitive metadata keys before DB write.
