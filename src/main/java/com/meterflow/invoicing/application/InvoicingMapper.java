package com.meterflow.invoicing.application;

import com.meterflow.invoicing.api.BillingRunItemResponse;
import com.meterflow.invoicing.api.BillingRunResponse;
import com.meterflow.invoicing.api.InvoiceHistoryResponse;
import com.meterflow.invoicing.api.InvoiceLineResponse;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.invoicing.api.InvoiceTaxLineResponse;
import com.meterflow.invoicing.api.TaxRuleResponse;
import com.meterflow.invoicing.domain.TaxRuleSpec;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunEntity;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceHistoryEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceLineEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceTaxLineEntity;
import com.meterflow.invoicing.infrastructure.persistence.TaxRuleEntity;

/**
 * Pure static mapper keeping JPA persistence entities encapsulated inside {@code invoicing}.
 */
final class InvoicingMapper {

    private InvoicingMapper() {
    }

    static TaxRuleResponse toTaxRuleResponse(TaxRuleEntity e) {
        return new TaxRuleResponse(
                e.getId(),
                e.getOrganizationId(),
                e.getCode(),
                e.getName(),
                e.getDescription(),
                e.getTaxType(),
                e.getRatePercent(),
                e.getCalculationMode(),
                e.getAppliesToCategory(),
                e.getPriorityOrder(),
                e.getEffectiveFrom(),
                e.getEffectiveTo(),
                e.isActive(),
                e.getVersion(),
                e.getCreatedAt(),
                e.getUpdatedAt()
        );
    }

    static TaxRuleSpec toTaxRuleSpec(TaxRuleEntity e) {
        return new TaxRuleSpec(
                e.getId(),
                e.getOrganizationId(),
                e.getCode(),
                e.getName(),
                e.getTaxType(),
                e.getRatePercent(),
                e.getCalculationMode(),
                e.getAppliesToCategory(),
                e.getPriorityOrder(),
                e.getEffectiveFrom(),
                e.getEffectiveTo(),
                e.isActive()
        );
    }

    static BillingRunResponse toBillingRunResponse(BillingRunEntity e) {
        return new BillingRunResponse(
                e.getId(),
                e.getOrganizationId(),
                e.getBillingPeriodStart(),
                e.getBillingPeriodEnd(),
                e.getCutoffTimestamp(),
                e.getTargetCustomerId(),
                e.getTargetSubscriptionId(),
                e.isAutoFinalize(),
                e.getSpringBatchJobExecutionId(),
                e.getStatus(),
                e.getTotalEligible(),
                e.getProcessedCount(),
                e.getSucceededCount(),
                e.getFailedCount(),
                e.getDraftInvoicesCreated(),
                e.getFinalizedInvoicesCreated(),
                e.getErrorSummary(),
                e.getRequestedBy(),
                e.getStartedAt(),
                e.getCompletedAt(),
                e.getVersion(),
                e.getCreatedAt(),
                e.getUpdatedAt()
        );
    }

    static BillingRunItemResponse toBillingRunItemResponse(BillingRunItemEntity e) {
        return new BillingRunItemResponse(
                e.getId(),
                e.getBillingRunId(),
                e.getOrganizationId(),
                e.getCustomerId(),
                e.getSubscriptionId(),
                e.getSubscriptionPeriodId(),
                e.getPricingPlanVersionId(),
                e.getPeriodStart(),
                e.getPeriodEnd(),
                e.getPartitionId(),
                e.getStatus(),
                e.getAttemptCount(),
                e.getInvoiceId(),
                e.getErrorCode(),
                e.getErrorMessage(),
                e.getProcessedAt()
        );
    }

    static InvoiceResponse toInvoiceResponse(InvoiceEntity e) {
        return new InvoiceResponse(
                e.getId(),
                e.getInvoiceNumber(),
                e.getOrganizationId(),
                e.getCustomerId(),
                e.getSubscriptionId(),
                e.getSubscriptionPeriodId(),
                e.getBillingRunId(),
                e.getPricingPlanId(),
                e.getPricingPlanVersionId(),
                e.getPricingCalculationId(),
                e.getCurrency(),
                e.getStatus(),
                e.getBillingPeriodStart(),
                e.getBillingPeriodEnd(),
                e.getIssueDate(),
                e.getDueDate(),
                e.getSubtotalAmount(),
                e.getDiscountTotalAmount(),
                e.getTaxTotalAmount(),
                e.getGrandTotalAmount(),
                e.getRoundingMode(),
                e.getFinalizedAt(),
                e.getVersion(),
                e.getCreatedAt(),
                e.getUpdatedAt()
        );
    }

    static InvoiceLineResponse toLineResponse(InvoiceLineEntity e) {
        return new InvoiceLineResponse(
                e.getId(),
                e.getInvoiceId(),
                e.getLineNumber(),
                e.getLineType(),
                e.getDescription(),
                e.getMetricId(),
                e.getMetricCode(),
                e.getPricingComponentId(),
                e.getPricingPlanVersionId(),
                e.getPricingCalculationId(),
                e.getPricingCalculationLineId(),
                e.getUsageAggregationId(),
                e.getUsageAggregationRevision(),
                e.getProrationAdjustmentId(),
                e.getQuantity(),
                e.getFreeAllowanceDeducted(),
                e.getBillableQuantity(),
                e.getUnitPrice(),
                e.getGrossAmount(),
                e.isTaxable(),
                e.getTaxAmount(),
                e.getNetAmount(),
                e.getCurrency(),
                e.getCalculationMetadata()
        );
    }

    static InvoiceTaxLineResponse toTaxLineResponse(InvoiceTaxLineEntity e) {
        return new InvoiceTaxLineResponse(
                e.getId(),
                e.getTaxRuleId(),
                e.getTaxRuleCodeSnapshot(),
                e.getTaxNameSnapshot(),
                e.getTaxTypeSnapshot(),
                e.getRatePercentSnapshot(),
                e.getCalculationModeSnapshot(),
                e.getApplicableCategory(),
                e.getTaxableBasisAmount(),
                e.getTaxAmount(),
                e.getCurrency(),
                e.getEffectiveAtUsed()
        );
    }

    static InvoiceHistoryResponse toHistoryResponse(InvoiceHistoryEntity e) {
        return new InvoiceHistoryResponse(
                e.getId(),
                e.getOrganizationId(),
                e.getInvoiceId(),
                e.getEventType(),
                e.getFromStatus(),
                e.getToStatus(),
                e.getActorUserId(),
                e.getActorIdentity(),
                e.getReason(),
                e.getMetadata(),
                e.getCreatedAt()
        );
    }
}
