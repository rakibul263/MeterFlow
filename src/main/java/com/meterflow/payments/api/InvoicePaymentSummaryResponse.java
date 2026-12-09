package com.meterflow.payments.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record InvoicePaymentSummaryResponse(
        UUID invoiceId,
        UUID organizationId,
        UUID customerId,
        UUID subscriptionId,
        CurrencyCode currency,
        BigDecimal invoiceGrandTotal,
        BigDecimal appliedCreditTotal,
        BigDecimal receivableReductionCreditNoteTotal,
        BigDecimal netPayableAfterCredits,
        BigDecimal settledPaidAmount,
        BigDecimal outstandingAmount,
        InvoicePaymentStatus paymentStatus,
        UUID lastPaymentId,
        PaymentStatus lastPaymentStatus,
        Instant dueDate,
        Instant paidAt,
        Instant updatedAt
) {
}
