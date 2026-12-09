# MeterFlow — Payment Processing Workflow

## 1. Entry Points

1. **Manual / Portal Payment**: `POST /api/v1/payments/invoices/{invoiceId}/pay` (optional `amount` for partial settlement when `meterflow.payments.allow-partial-payments = true`).
2. **Automatic Finalization Collection**: [PaymentsEventListeners.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/application/PaymentsEventListeners.java) listens to `InvoiceFinalizedEvent` and triggers collection when `meterflow.payments.auto-collect-on-finalization = true` and `outstandingAmount > 0`.
3. **Uncertain Outcome Review Resolution**: `POST /api/v1/payments/{paymentId}/resolve-review` settles or fails payments left in `REQUIRES_REVIEW` after `TIMEOUT` responses.

## 2. Step-by-Step Execution

1. **Authorization & Tenant Scope**: `PaymentOrganizationContextResolver` requires `BILLING_MANAGE` on the active organization derived strictly from server-side memberships.
2. **TX1 (`PaymentTransactionHelper.prepareNewPaymentAttempt`)**:
   - Acquires advisory lock if `Idempotency-Key` is provided and verifies canonical fingerprint (`invoiceId`, normalized `amount`, `currency`, `maskedToken`), throwing `IDEMPOTENCY_CONFLICT` (`409`) on mismatch or replaying the prior `PaymentResponse` on match.
   - Reads finalized invoice via `InvoiceQueryApi` (`DRAFT`/`VOIDED` rejected with `409 INVOICE_NOT_PAYABLE`).
   - Locks `invoice_payment_statuses` (`FOR UPDATE`), checks no active in-flight payment (`409 PAYMENT_ALREADY_IN_FLIGHT`), computes `outstandingAmount`, validates charge bounds, and persists `Payment (PROCESSING)` + `PaymentAttempt #1 (INITIATED)`. Commits TX1.
3. **Provider Invocation (Outside DB Transaction)**: Calls `PaymentProvider.charge(...)`.
4. **TX2 (`PaymentTransactionHelper.completePreparedAttempt`)**:
   - `SUCCEEDED`: Transitions `Payment -> SUCCEEDED`, syncs `invoice_payment_statuses` (`PARTIALLY_PAID` or `PAID`), recovers any open `DunningRecord` if remaining balance reached `0`, updates customer account & eligible subscriptions, writes `outbox_events` + `PaymentSucceededEvent`.
   - `TIMEOUT`: Marks `Payment` & `PaymentAttempt` `REQUIRES_REVIEW` (blocking conflicting retries until operator resolution).
   - `DECLINED / INSUFFICIENT_FUNDS / TEMPORARY_ERROR`: Marks `Payment -> FAILED`, creates a `DunningRecord (PAST_DUE)` with Day 1 / Day 3 / Day 7 `payment_retries` (if not already open; preserving existing retry clocks if already delinquent), marks subscription `PAST_DUE`, and emits `PaymentFailedEvent`, `DunningRetryScheduledEvent`, `DunningEscalatedEvent`, and `AccountPaymentStatusChangedEvent`.
5. **Failure Recovery Guard**: If TX2 fails after TX1 commit, `markUnexpectedExceptionRequiresReview` flags the attempt `REQUIRES_REVIEW` in `REQUIRES_NEW` so no payment silently disappears.
