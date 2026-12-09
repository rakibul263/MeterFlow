package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record CorrectionRequestResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID invoiceId,
        UUID disputeId,
        List<UUID> targetLineIds,
        String targetLineScope,
        CurrencyCode currency,
        CreditNoteSettlementType settlementType,
        BigDecimal proposedSubtotalAmount,
        BigDecimal proposedTaxAmount,
        BigDecimal proposedTotalAmount,
        String reason,
        Map<String, Object> supportingEvidence,
        CorrectionRequestStatus status,
        String createdByIdentity,
        String reviewedByIdentity,
        Instant reviewedAt,
        String reviewNotes,
        UUID resultingCreditNoteId,
        Instant executedAt,
        List<CorrectionApprovalResponse> approvals,
        Instant createdAt,
        Instant updatedAt
) {
}
