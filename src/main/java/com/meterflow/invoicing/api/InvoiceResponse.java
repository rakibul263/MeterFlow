package com.meterflow.invoicing.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Header representation of an invoice (DRAFT, FINALIZED, or VOIDED).
 */
public record InvoiceResponse(
        UUID id,
        String invoiceNumber,
        UUID organizationId,
        UUID customerId,
        UUID subscriptionId,
        UUID subscriptionPeriodId,
        UUID billingRunId,
        UUID pricingPlanId,
        UUID pricingPlanVersionId,
        UUID pricingCalculationId,
        CurrencyCode currency,
        InvoiceStatus status,
        Instant billingPeriodStart,
        Instant billingPeriodEnd,
        Instant issueDate,
        Instant dueDate,
        BigDecimal subtotalAmount,
        BigDecimal discountTotalAmount,
        BigDecimal taxTotalAmount,
        BigDecimal grandTotalAmount,
        String roundingMode,
        Instant finalizedAt,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
}
