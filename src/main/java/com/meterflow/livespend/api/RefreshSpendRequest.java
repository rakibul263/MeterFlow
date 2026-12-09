package com.meterflow.livespend.api;

import java.util.UUID;

public record RefreshSpendRequest(
        UUID customerId,
        UUID subscriptionId
) {
}
