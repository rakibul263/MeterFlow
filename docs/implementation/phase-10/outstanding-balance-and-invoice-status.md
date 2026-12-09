# MeterFlow — Outstanding Balance and Invoice Status Integration

## 1. Preserving Phase 7 Finalized Invoice Immutability

[V7__init_billing_and_invoicing.sql](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/db/migration/V7__init_billing_and_invoicing.sql) enforces trigger `trg_invoices_immutable_finalized` blocking any `UPDATE` or `DELETE` on `FINALIZED` rows in `invoices`, `invoice_lines`, and `invoice_tax_lines`.

Phase 10 honors this contract by storing post-finalization collection projections in `invoice_payment_statuses` (`V10`) and exposing read APIs via [PaymentExecutionService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/application/PaymentExecutionService.java) (`GET /api/v1/payments/invoices/{invoiceId}/summary`).

## 2. Authoritative Payable Formula

Phase 10 delegates credit and credit-note accounting exclusively to Phase 8 [CreditQueryApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/api/CreditQueryApi.java):

$$\text{NetPayableAfterCredits} = \text{CreditQueryApi.findInvoiceCreditSummary}(\text{orgId}, \text{invoiceId}).\text{remainingOutstandingAmount}$$
$$\text{OutstandingPayable} = \max\Big(0,\ \text{NetPayableAfterCredits} - \sum_{\text{status}=\text{SUCCEEDED}} \text{payment.amount}\Big)$$

All intermediate calculations use `BigDecimal` / `Money` rounded cleanly to currency minor scale `2` via `RoundingMode.HALF_EVEN` (`ADR-004`).

## 3. Event-Driven Reconciliation with Credits

`PaymentsEventListeners` subscribes to Phase 8 `CreditAppliedToInvoiceEvent` and `CreditNoteFinalizedEvent`. Whenever credits or credit notes reduce `outstandingAmount` to `0` on an invoice currently in dunning:
1. `invoice_payment_statuses` transitions cleanly (`PAID` if payments contributed, else `SETTLED_BY_CREDITS`).
2. Any open `DunningRecord` recovers immediately (`CREDIT_RECOVERY`), cancelling pending `SCHEDULED` retries and triggering conservative customer account / subscription reactivation.
3. Scheduled retries also re-check `outstandingAmount` inside `claimDunningRetryForExecution` before calling `PaymentProvider`, preventing redundant charges if credits arrived concurrently.
