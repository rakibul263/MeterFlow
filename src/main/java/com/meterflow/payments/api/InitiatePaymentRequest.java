package com.meterflow.payments.api;

import com.meterflow.shared.domain.CurrencyCode;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Tenant-initiated payment request against a finalized payable invoice.
 * Contains no outcome-override field so callers cannot bypass provider verification.
 */
public record InitiatePaymentRequest(
        @DecimalMin(value = "0.01", message = "Payment amount must be greater than zero")
        @Digits(integer = 15, fraction = 4, message = "Amount precision exceeds maximum supported digits")
        BigDecimal amount,
        CurrencyCode currency,
        @Size(max = 120, message = "Payment method token must not exceed 120 characters")
        String paymentMethodToken,
        @Size(max = 500, message = "Reason must not exceed 500 characters")
        String reason
) {
}
