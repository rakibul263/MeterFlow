package com.meterflow.credits.application;

import com.meterflow.credits.api.CorrectionApprovalResponse;
import com.meterflow.credits.api.CorrectionRequestResponse;
import com.meterflow.credits.api.CreditAccountResponse;
import com.meterflow.credits.api.CreditApplicationResponse;
import com.meterflow.credits.api.CreditGrantResponse;
import com.meterflow.credits.api.CreditLedgerEntryResponse;
import com.meterflow.credits.api.CreditNoteLineResponse;
import com.meterflow.credits.api.CreditNoteResponse;
import com.meterflow.credits.api.CreditReversalResponse;
import com.meterflow.credits.api.DisputeHistoryResponse;
import com.meterflow.credits.api.DisputeResponse;
import com.meterflow.credits.api.InvoiceCreditSummaryResponse;
import com.meterflow.credits.api.LateEventAdjustmentResponse;
import com.meterflow.credits.api.RefundRecordResponse;
import com.meterflow.credits.infrastructure.persistence.CorrectionApprovalEntity;
import com.meterflow.credits.infrastructure.persistence.CorrectionRequestEntity;
import com.meterflow.credits.infrastructure.persistence.CreditAccountEntity;
import com.meterflow.credits.infrastructure.persistence.CreditApplicationEntity;
import com.meterflow.credits.infrastructure.persistence.CreditGrantEntity;
import com.meterflow.credits.infrastructure.persistence.CreditLedgerEntryEntity;
import com.meterflow.credits.infrastructure.persistence.CreditNoteEntity;
import com.meterflow.credits.infrastructure.persistence.CreditNoteLineEntity;
import com.meterflow.credits.infrastructure.persistence.CreditReversalEntity;
import com.meterflow.credits.infrastructure.persistence.DisputeEntity;
import com.meterflow.credits.infrastructure.persistence.DisputeHistoryEntity;
import com.meterflow.credits.infrastructure.persistence.InvoiceCreditSummaryEntity;
import com.meterflow.credits.infrastructure.persistence.LateEventAdjustmentEntity;
import com.meterflow.credits.infrastructure.persistence.RefundRecordEntity;

import java.math.BigDecimal;
import java.util.List;

/**
 * Stateless DTO mapper isolating internal JPA entities from exported {@code credits::api} projections.
 */
public final class CreditsMapper {

    private CreditsMapper() {
    }

    public static CreditAccountResponse toAccountResponse(CreditAccountEntity e) {
        return new CreditAccountResponse(
                e.getId(), e.getOrganizationId(), e.getCustomerId(), e.getCurrency(), e.getStatus(),
                e.getAvailableBalanceAmount(), e.getGrantedTotalAmount(), e.getPurchasedTotalAmount(),
                e.getAppliedTotalAmount(), e.getReversedTotalAmount(), e.getExpiredTotalAmount(),
                e.getAdjustedTotalAmount(), e.getVersion(), e.getCreatedAt(), e.getUpdatedAt()
        );
    }

    public static CreditLedgerEntryResponse toLedgerResponse(CreditLedgerEntryEntity e) {
        return new CreditLedgerEntryResponse(
                e.getId(), e.getOrganizationId(), e.getCustomerId(), e.getCreditAccountId(),
                e.getTransactionType(), e.getAmount(), e.getSignedWalletDelta(), e.getBalanceAfter(),
                e.getCurrency(), e.getReferenceType(), e.getReferenceId(), e.getReversalOfEntryId(),
                e.getDescription(), e.getActorIdentity(), e.getEffectiveAt(), e.getMetadata(), e.getCreatedAt()
        );
    }

    public static CreditGrantResponse toGrantResponse(CreditGrantEntity e) {
        return new CreditGrantResponse(
                e.getId(), e.getOrganizationId(), e.getCustomerId(), e.getCreditAccountId(),
                e.getSourceType(), e.getCategory(), e.getCurrency(), e.getOriginalAmount(),
                e.getRemainingAmount(), e.getExpiredAmount(), e.getReversedAmount(), e.getExpiresAt(),
                e.getStatus(), e.getExternalFundingRef(), e.isExternalConfirmed(), e.getReferenceId(),
                e.getReason(), e.getActorIdentity(), e.getCreatedAt(), e.getUpdatedAt()
        );
    }

    public static InvoiceCreditSummaryResponse toInvoiceSummaryResponse(InvoiceCreditSummaryEntity s) {
        BigDecimal remCorrectable = s.getInvoiceGrandTotal().subtract(s.getCreditNoteTotal());
        return new InvoiceCreditSummaryResponse(
                s.getInvoiceId(), s.getOrganizationId(), s.getCustomerId(), s.getCurrency(),
                s.getInvoiceSubtotal(), s.getInvoiceTaxTotal(), s.getInvoiceGrandTotal(),
                s.getAppliedCreditTotal(), s.getCreditNoteSubtotal(), s.getCreditNoteTax(),
                s.getCreditNoteTotal(), s.getReceivableReductionCnTotal(),
                s.remainingOutstandingAmount(),
                remCorrectable.max(BigDecimal.ZERO.setScale(s.getCurrency().minorUnitScale())),
                s.getUpdatedAt()
        );
    }

    public static CreditApplicationResponse toApplicationResponse(CreditApplicationEntity e, BigDecimal remainingOutstanding) {
        return new CreditApplicationResponse(
                e.getId(), e.getOrganizationId(), e.getCustomerId(), e.getCreditAccountId(),
                e.getInvoiceId(), e.getCurrency(), e.getAppliedAmount(), e.getReversedAmount(),
                e.getStatus(), e.getLedgerEntryId(), e.getReason(), e.getActorIdentity(),
                e.getAppliedAt(), remainingOutstanding
        );
    }

    public static CreditNoteLineResponse toCreditNoteLineResponse(CreditNoteLineEntity e) {
        return new CreditNoteLineResponse(
                e.getId(), e.getCreditNoteId(), e.getLineNumber(), e.getOriginalInvoiceLineId(),
                e.getDescription(), e.getQuantity(), e.getSubtotalAmount(), e.getTaxAmount(),
                e.getTotalAmount(), e.getTaxRuleId(), e.getTaxRateSnapshot(), e.getCurrency(),
                e.getCalculationMetadata()
        );
    }

    public static CreditNoteResponse toCreditNoteResponse(CreditNoteEntity e, List<CreditNoteLineEntity> lines) {
        return new CreditNoteResponse(
                e.getId(), e.getCreditNoteNumber(), e.getOrganizationId(), e.getCustomerId(),
                e.getInvoiceId(), e.getCorrectionRequestId(), e.getCurrency(), e.getSettlementType(),
                e.getStatus(), e.getSubtotalAmount(), e.getTaxAmount(), e.getTotalAmount(),
                e.getReason(), e.getCreatedByIdentity(), e.getApprovedByIdentity(),
                e.getApprovedAt(), e.getFinalizedAt(), e.getCreditGrantId(), e.getLedgerEntryId(),
                e.getVersion(), e.getCreatedAt(), e.getUpdatedAt(),
                lines.stream().map(CreditsMapper::toCreditNoteLineResponse).toList()
        );
    }

    public static DisputeResponse toDisputeResponse(DisputeEntity e) {
        return new DisputeResponse(
                e.getId(), e.getOrganizationId(), e.getCustomerId(), e.getInvoiceId(),
                e.getInvoiceLineId(), e.getCategory(), e.getStatus(), e.getCustomerExplanation(),
                e.getInternalNotes(), e.getOpenedByIdentity(), e.getAssignedReviewerUserId(),
                e.getAssignedReviewerIdentity(), e.getResolutionOutcome(),
                e.getResolvedByIdentity(), e.getResolvedAt(), e.getVersion(),
                e.getCreatedAt(), e.getUpdatedAt()
        );
    }

    public static DisputeHistoryResponse toDisputeHistoryResponse(DisputeHistoryEntity e) {
        return new DisputeHistoryResponse(
                e.getId(), e.getOrganizationId(), e.getDisputeId(), e.getEventType(),
                e.getFromStatus(), e.getToStatus(), e.getActorIdentity(), e.getReason(),
                e.getMetadata(), e.getCreatedAt()
        );
    }

    public static CorrectionApprovalResponse toApprovalResponse(CorrectionApprovalEntity e) {
        return new CorrectionApprovalResponse(
                e.getId(), e.getCorrectionRequestId(), e.getDecision(),
                e.getActorIdentity(), e.getComment(), e.getDecidedAt()
        );
    }

    public static CorrectionRequestResponse toCorrectionResponse(
            CorrectionRequestEntity e,
            List<CorrectionApprovalEntity> approvals
    ) {
        return new CorrectionRequestResponse(
                e.getId(), e.getOrganizationId(), e.getCustomerId(), e.getInvoiceId(),
                e.getDisputeId(), e.getTargetLineIds(), e.getTargetLineScope(), e.getCurrency(),
                e.getSettlementType(), e.getProposedSubtotalAmount(), e.getProposedTaxAmount(),
                e.getProposedTotalAmount(), e.getReason(), e.getSupportingEvidence(), e.getStatus(),
                e.getCreatedByIdentity(), e.getReviewedByIdentity(), e.getReviewedAt(),
                e.getReviewNotes(), e.getResultingCreditNoteId(), e.getExecutedAt(),
                approvals.stream().map(CreditsMapper::toApprovalResponse).toList(),
                e.getCreatedAt(), e.getUpdatedAt()
        );
    }

    public static CreditReversalResponse toReversalResponse(CreditReversalEntity e) {
        return new CreditReversalResponse(
                e.getId(), e.getOrganizationId(), e.getCustomerId(), e.getCreditAccountId(),
                e.getTargetType(), e.getTargetId(), e.getReversalAmount(), e.getCurrency(),
                e.getLedgerEntryId(), e.getReason(), e.getActorIdentity(), e.getReversedAt()
        );
    }

    public static RefundRecordResponse toRefundResponse(RefundRecordEntity e) {
        return new RefundRecordResponse(
                e.getId(), e.getOrganizationId(), e.getCustomerId(), e.getInvoiceId(),
                e.getCreditNoteId(), e.getCurrency(), e.getRefundAmount(), e.getStatus(),
                e.getLedgerEntryId(), e.getReason(), e.getActorIdentity(), e.getCreatedAt()
        );
    }

    public static LateEventAdjustmentResponse toLateAdjustmentResponse(LateEventAdjustmentEntity e) {
        return new LateEventAdjustmentResponse(
                e.getId(), e.getOrganizationId(), e.getCustomerId(), e.getSubscriptionId(),
                e.getSubscriptionPeriodId(), e.getOriginalInvoiceId(),
                e.getOriginalPricingPlanVersionId(), e.getOriginalPricingCalculationId(),
                e.getResultingPricingCalculationId(), e.getAggregationRevisionSignature(),
                e.getCurrency(), e.getOriginalSubtotal(), e.getRecalculatedSubtotal(),
                e.getNetSubtotalDelta(), e.getTaxDelta(), e.getNetTotalDelta(),
                e.getAdjustmentDirection(), e.getStatus(), e.getResultingCreditNoteId(),
                e.getEvidencePayload(), e.getDetectedAt(), e.getSettledAt()
        );
    }
}
