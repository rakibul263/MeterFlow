package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

public record CreditNoteLineResponse(
        UUID id,
        UUID creditNoteId,
        int lineNumber,
        UUID originalInvoiceLineId,
        String description,
        BigDecimal quantity,
        BigDecimal subtotalAmount,
        BigDecimal taxAmount,
        BigDecimal totalAmount,
        UUID taxRuleId,
        BigDecimal taxRateSnapshot,
        CurrencyCode currency,
        Map<String, Object> calculationMetadata
) {
}
