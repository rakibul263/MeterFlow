package com.meterflow.credits.api;

import java.util.List;
import java.util.UUID;

public record CustomerCreditsSummaryResponse(
        UUID organizationId,
        UUID customerId,
        List<CreditAccountResponse> accounts
) {
}
