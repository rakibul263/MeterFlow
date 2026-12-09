package com.meterflow.payments.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DunningRecordResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID invoiceId,
        UUID subscriptionId,
        UUID paymentId,
        CurrencyCode currency,
        BigDecimal originalDueAmount,
        BigDecimal currentOutstandingAmount,
        DunningState state,
        int currentStep,
        Instant initialFailedAt,
        Instant nextRetryAt,
        Instant suspendedAt,
        Instant resolvedAt,
        String resolutionReason,
        String lastFailureCode,
        String lastFailureReason,
        long version,
        Instant createdAt,
        Instant updatedAt,
        List<PaymentRetryResponse> retries,
        List<DunningHistoryResponse> history
) {
}
