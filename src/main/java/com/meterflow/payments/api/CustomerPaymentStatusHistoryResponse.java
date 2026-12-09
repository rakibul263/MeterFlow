package com.meterflow.payments.api;

import java.time.Instant;
import java.util.UUID;

public record CustomerPaymentStatusHistoryResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        CustomerPaymentAccountStatus fromStatus,
        CustomerPaymentAccountStatus toStatus,
        AccountStatusTriggerType triggerType,
        UUID paymentId,
        UUID dunningRecordId,
        String reason,
        UUID actorUserId,
        String actorIdentity,
        Instant createdAt
) {
}
