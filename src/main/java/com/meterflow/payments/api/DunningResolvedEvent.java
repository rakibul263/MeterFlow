package com.meterflow.payments.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record DunningResolvedEvent(
        UUID eventId,
        UUID dunningRecordId,
        UUID organizationId,
        UUID customerId,
        UUID invoiceId,
        UUID subscriptionId,
        UUID paymentId,
        DunningState fromState,
        DunningState toState,
        BigDecimal originalDueAmount,
        CurrencyCode currency,
        String resolutionReason,
        Instant resolvedAt
) {
}
