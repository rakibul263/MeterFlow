package com.meterflow.payments.api;

import java.time.Instant;
import java.util.UUID;

public record AccountPaymentStatusChangedEvent(
        UUID eventId,
        UUID organizationId,
        UUID customerId,
        CustomerPaymentAccountStatus fromStatus,
        CustomerPaymentAccountStatus toStatus,
        AccountStatusTriggerType triggerType,
        UUID paymentId,
        UUID dunningRecordId,
        String reason,
        Instant changedAt
) {
}
