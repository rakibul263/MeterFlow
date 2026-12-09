package com.meterflow.payments.domain;

import com.meterflow.payments.api.DunningState;
import com.meterflow.payments.api.InvoicePaymentStatus;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Pure monetary calculator resolving net invoice payable after Phase 8 credits/credit notes
 * minus settled payments using ADR-004 HALF_EVEN precision without touching finalized invoices.
 */
@Component
public class InvoicePayableCalculator {

    public PayableSnapshot computePayable(
            BigDecimal invoiceGrandTotalRaw,
            BigDecimal remainingAfterCreditsRaw,
            BigDecimal settledPaidRaw,
            CurrencyCode currency,
            DunningState activeDunningState
    ) {
        Objects.requireNonNull(currency, "currency must not be null");
        Money grandTotal = Money.ofNonNegative(
                invoiceGrandTotalRaw != null ? invoiceGrandTotalRaw : BigDecimal.ZERO, currency);
        Money afterCredits = Money.ofNonNegative(
                remainingAfterCreditsRaw != null ? remainingAfterCreditsRaw : grandTotal.amount(), currency);
        if (afterCredits.compareTo(grandTotal) > 0) {
            afterCredits = grandTotal;
        }
        Money settledPaid = Money.ofNonNegative(
                settledPaidRaw != null ? settledPaidRaw : BigDecimal.ZERO, currency);

        Money outstanding = afterCredits.amount().compareTo(settledPaid.amount()) > 0
                ? afterCredits.subtract(settledPaid)
                : Money.zero(currency);

        InvoicePaymentStatus status = deriveStatus(grandTotal, afterCredits, settledPaid, outstanding, activeDunningState);
        return new PayableSnapshot(grandTotal, afterCredits, settledPaid, outstanding, status);
    }

    public Money resolveRequestedChargeAmount(
            BigDecimal requestedAmountRaw,
            CurrencyCode requestedCurrency,
            Money outstanding,
            boolean partialPaymentsAllowed
    ) {
        Objects.requireNonNull(outstanding, "outstanding must not be null");
        if (requestedCurrency != null && requestedCurrency != outstanding.currency()) {
            throw new PaymentException(
                    PaymentErrorCode.CURRENCY_MISMATCH,
                    "Requested payment currency " + requestedCurrency
                            + " does not match invoice currency " + outstanding.currency() + "."
            );
        }
        if (outstanding.isZero()) {
            throw new PaymentException(
                    PaymentErrorCode.INVOICE_ALREADY_SETTLED,
                    "Invoice has no remaining payable balance."
            );
        }
        if (requestedAmountRaw == null) {
            return outstanding;
        }
        if (requestedAmountRaw.compareTo(BigDecimal.ZERO) <= 0) {
            throw new PaymentException(
                    PaymentErrorCode.INVALID_PAYMENT_AMOUNT,
                    "Requested payment amount must be strictly greater than zero."
            );
        }
        Money requested = Money.ofNonNegative(requestedAmountRaw, outstanding.currency());
        if (requested.isZero()) {
            throw new PaymentException(
                    PaymentErrorCode.INVALID_PAYMENT_AMOUNT,
                    "Requested payment amount rounds to zero in currency " + outstanding.currency() + "."
            );
        }
        if (requested.compareTo(outstanding) > 0) {
            throw new PaymentException(
                    PaymentErrorCode.PAYMENT_EXCEEDS_OUTSTANDING_BALANCE,
                    "Requested payment amount (" + requested.amount().toPlainString()
                            + ") exceeds remaining payable balance (" + outstanding.amount().toPlainString() + ")."
            );
        }
        if (!partialPaymentsAllowed && requested.compareTo(outstanding) < 0) {
            throw new PaymentException(
                    PaymentErrorCode.PARTIAL_PAYMENTS_DISABLED,
                    "Partial payments are disabled; full outstanding amount ("
                            + outstanding.amount().toPlainString() + ") is required."
            );
        }
        return requested;
    }

    private InvoicePaymentStatus deriveStatus(
            Money grandTotal,
            Money afterCredits,
            Money settledPaid,
            Money outstanding,
            DunningState activeDunningState
    ) {
        if (grandTotal.isZero()) {
            return InvoicePaymentStatus.NOT_REQUIRED;
        }
        if (outstanding.isZero()) {
            return settledPaid.amount().compareTo(BigDecimal.ZERO) > 0
                    ? InvoicePaymentStatus.PAID
                    : InvoicePaymentStatus.SETTLED_BY_CREDITS;
        }
        if (activeDunningState == DunningState.SUSPENDED) {
            return InvoicePaymentStatus.SUSPENDED;
        }
        if (activeDunningState == DunningState.PAST_DUE || activeDunningState == DunningState.RETRYING) {
            return InvoicePaymentStatus.PAST_DUE;
        }
        if (settledPaid.amount().compareTo(BigDecimal.ZERO) > 0) {
            return InvoicePaymentStatus.PARTIALLY_PAID;
        }
        if (afterCredits.compareTo(grandTotal) < 0) {
            return InvoicePaymentStatus.PARTIALLY_PAID;
        }
        return InvoicePaymentStatus.UNPAID;
    }

    public record PayableSnapshot(
            Money grandTotal,
            Money netPayableAfterCredits,
            Money settledPaid,
            Money outstanding,
            InvoicePaymentStatus paymentStatus
    ) {
    }
}
