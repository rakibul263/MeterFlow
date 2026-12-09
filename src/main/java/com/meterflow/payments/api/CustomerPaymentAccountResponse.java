package com.meterflow.payments.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CustomerPaymentAccountResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        CustomerPaymentAccountStatus paymentStatus,
        int activeDunningCount,
        long unresolvedSuspendedCount,
        long unresolvedPastDueCount,
        boolean manualSuspensionHold,
        String suspensionReason,
        Instant pastDueSince,
        Instant suspendedAt,
        Instant reactivatedAt,
        Instant lastPaymentFailureAt,
        Instant lastPaymentSucceededAt,
        Instant updatedAt,
        List<CustomerPaymentStatusHistoryResponse> history
) {
}
