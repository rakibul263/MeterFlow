package com.meterflow.invoicing.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Spring Modulith integration event emitted transactionally when an invoice transitions to FINALIZED.
 */
public record InvoiceFinalizedEvent(
        UUID invoiceId,
        String invoiceNumber,
        UUID organizationId,
        UUID customerId,
        UUID subscriptionId,
        UUID subscriptionPeriodId,
        CurrencyCode currency,
        BigDecimal subtotalAmount,
        BigDecimal taxTotalAmount,
        BigDecimal grandTotalAmount,
        Instant issueDate,
        Instant dueDate,
        Instant finalizedAt
) {
}
