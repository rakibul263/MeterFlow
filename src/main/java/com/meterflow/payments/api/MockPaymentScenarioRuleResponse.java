package com.meterflow.payments.api;

import java.util.UUID;

public record MockPaymentScenarioRuleResponse(
        UUID id,
        UUID invoiceId,
        UUID customerId,
        String paymentMethodToken,
        Integer attemptNumber,
        PaymentProviderOutcome outcome,
        String reason
) {
}
