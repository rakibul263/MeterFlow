package com.meterflow.payments.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DunningRetryScheduledEvent(
        UUID eventId,
        UUID dunningRecordId,
        UUID organizationId,
        UUID customerId,
        UUID invoiceId,
        UUID subscriptionId,
        UUID paymentId,
        BigDecimal dueAmount,
        CurrencyCode currency,
        List<Instant> scheduledRetryInstants,
        Instant nextRetryAt,
        Instant occurredAt
) {
}
