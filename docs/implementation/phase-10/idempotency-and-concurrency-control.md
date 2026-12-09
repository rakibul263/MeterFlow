# MeterFlow — Idempotency and Concurrency Control

## 1. Multi-Layer Duplicate Prevention

| Layer | Mechanism | Scope & Effect |
|---|---|---|
| API Idempotency | PostgreSQL `pg_advisory_xact_lock(hashtext('PAY:' \|\| orgId \|\| ':' \|\| key))` + `uq_payments_org_idempotency` | Serializes concurrent client retries carrying identical `Idempotency-Key`; replays cached `PaymentResponse` (`200 OK`) if identical payload or raises `409 IDEMPOTENCY_CONFLICT` if fingerprint differs. |
| Active Receivable Lock | `invoice_payment_statuses` row lock (`SELECT ... FOR UPDATE`) + partial unique index `uq_payments_one_inflight_invoice` (`WHERE status IN ('PENDING', 'PROCESSING', 'REQUIRES_REVIEW')`) | Prevents concurrent payments with distinct keys from double-charging the same finalized invoice simultaneously. |
| Provider Replay Guard | `providerIdempotencyKey` (`<paymentId>:<attemptNumber>` or `RETRY:<retryId>:<paymentId>:<attemptNumber>`) | Ensures repeated gateway calls for the same attempt return identical provider outcome cleanly. |
| Dunning Claim Queue | `SELECT ... FROM payment_retries WHERE status = 'SCHEDULED' AND scheduled_at <= :now FOR UPDATE SKIP LOCKED` | Guarantees multiple concurrent poller instances never claim or double-execute the same Day 1 / Day 3 / Day 7 retry. |
| Single Open Dunning | Partial unique index `uq_dunning_active_invoice` (`WHERE state IN ('PAST_DUE', 'RETRYING', 'SUSPENDED')`) | Prevents parallel failure paths from creating duplicate active dunning timelines for one invoice. |
| First-Create Race Guard | `ON CONFLICT DO NOTHING` in [JdbcPaymentsLockHelper.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/infrastructure/persistence/JdbcPaymentsLockHelper.java) | Eliminates unique-key exceptions when concurrent events initialize `customer_payment_accounts` or `invoice_payment_statuses`. |

## 2. Anti-Gaming Retry Timer Invariant

If a customer or operator manually submits a failing payment attempt while a `DunningRecord` is already open (`PAST_DUE` or `SUSPENDED`), the failure updates attempt history and `last_failure_*` diagnostics but **does not reset** the existing `initial_failed_at` or `Day 1 / Day 3 / Day 7` retry schedule.
