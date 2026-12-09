package com.meterflow.payments.application;

import com.meterflow.payments.api.CustomerPaymentAccountResponse;
import com.meterflow.payments.api.CustomerPaymentStatusHistoryResponse;
import com.meterflow.payments.api.DunningHistoryResponse;
import com.meterflow.payments.api.DunningRecordResponse;
import com.meterflow.payments.api.InvoicePaymentSummaryResponse;
import com.meterflow.payments.api.PaymentAttemptResponse;
import com.meterflow.payments.api.PaymentResponse;
import com.meterflow.payments.api.PaymentRetryResponse;
import com.meterflow.payments.infrastructure.persistence.CustomerPaymentAccountEntity;
import com.meterflow.payments.infrastructure.persistence.CustomerPaymentStatusHistoryEntity;
import com.meterflow.payments.infrastructure.persistence.DunningHistoryEntity;
import com.meterflow.payments.infrastructure.persistence.DunningRecordEntity;
import com.meterflow.payments.infrastructure.persistence.InvoicePaymentStatusEntity;
import com.meterflow.payments.infrastructure.persistence.PaymentAttemptEntity;
import com.meterflow.payments.infrastructure.persistence.PaymentEntity;
import com.meterflow.payments.infrastructure.persistence.PaymentRetryEntity;

import java.math.BigDecimal;
import java.util.List;

public final class PaymentMapper {

    private PaymentMapper() {
    }

    public static PaymentAttemptResponse toAttemptResponse(PaymentAttemptEntity e) {
        return new PaymentAttemptResponse(
                e.getId(),
                e.getPaymentId(),
                e.getAttemptNumber(),
                e.getTriggerSource(),
                e.getDunningRetryId(),
                e.getProviderName(),
                e.getProviderReference(),
                e.getStatus(),
                e.getFailureCode(),
                e.getFailureDescription(),
                e.getProviderMetadata(),
                e.getDurationMs(),
                e.getInitiatedAt(),
                e.getCompletedAt()
        );
    }

    public static PaymentResponse toPaymentResponse(PaymentEntity e, List<PaymentAttemptEntity> attempts) {
        return new PaymentResponse(
                e.getId(),
                e.getOrganizationId(),
                e.getCustomerId(),
                e.getInvoiceId(),
                e.getSubscriptionId(),
                e.getCurrency(),
                e.getAmount(),
                e.getStatus(),
                e.getProviderName(),
                e.getProviderPaymentRef(),
                e.getPaymentMethodTokenMasked(),
                e.getInitiationSource(),
                e.getIdempotencyKey(),
                e.getAttemptCount(),
                e.getFailureCode(),
                e.getFailureReason(),
                e.getInitiatedAt(),
                e.getCompletedAt(),
                e.getVersion(),
                e.getCreatedAt(),
                e.getUpdatedAt(),
                attempts.stream().map(PaymentMapper::toAttemptResponse).toList()
        );
    }

    public static PaymentRetryResponse toRetryResponse(PaymentRetryEntity e) {
        return new PaymentRetryResponse(
                e.getId(),
                e.getDunningRecordId(),
                e.getPaymentId(),
                e.getInvoiceId(),
                e.getRetryDayOffset(),
                e.getScheduledAt(),
                e.getStatus(),
                e.getClaimedAt(),
                e.getExecutedAt(),
                e.getAttemptId(),
                e.getFailureCode(),
                e.getFailureReason()
        );
    }

    public static DunningHistoryResponse toDunningHistoryResponse(DunningHistoryEntity e) {
        return new DunningHistoryResponse(
                e.getId(),
                e.getDunningRecordId(),
                e.getEventType(),
                e.getFromState(),
                e.getToState(),
                e.getRetryDayOffset(),
                e.getPaymentId(),
                e.getAttemptId(),
                e.getActorUserId(),
                e.getActorIdentity(),
                e.getReason(),
                e.getMetadata(),
                e.getCreatedAt()
        );
    }

    public static DunningRecordResponse toDunningResponse(
            DunningRecordEntity e,
            BigDecimal currentOutstandingAmount,
            List<PaymentRetryEntity> retries,
            List<DunningHistoryEntity> history
    ) {
        return new DunningRecordResponse(
                e.getId(),
                e.getOrganizationId(),
                e.getCustomerId(),
                e.getInvoiceId(),
                e.getSubscriptionId(),
                e.getPaymentId(),
                e.getCurrency(),
                e.getOriginalDueAmount(),
                currentOutstandingAmount,
                e.getState(),
                e.getCurrentStep(),
                e.getInitialFailedAt(),
                e.getNextRetryAt(),
                e.getSuspendedAt(),
                e.getResolvedAt(),
                e.getResolutionReason(),
                e.getLastFailureCode(),
                e.getLastFailureReason(),
                e.getVersion(),
                e.getCreatedAt(),
                e.getUpdatedAt(),
                retries.stream().map(PaymentMapper::toRetryResponse).toList(),
                history.stream().map(PaymentMapper::toDunningHistoryResponse).toList()
        );
    }

    public static InvoicePaymentSummaryResponse toInvoiceSummaryResponse(
            InvoicePaymentStatusEntity e,
            BigDecimal appliedCreditTotal,
            BigDecimal receivableReductionCreditNoteTotal
    ) {
        return new InvoicePaymentSummaryResponse(
                e.getInvoiceId(),
                e.getOrganizationId(),
                e.getCustomerId(),
                e.getSubscriptionId(),
                e.getCurrency(),
                e.getInvoiceGrandTotal(),
                appliedCreditTotal,
                receivableReductionCreditNoteTotal,
                e.getNetPayableAfterCredits(),
                e.getSettledPaidAmount(),
                e.getOutstandingAmount(),
                e.getPaymentStatus(),
                e.getLastPaymentId(),
                e.getLastPaymentStatus(),
                e.getDueDate(),
                e.getPaidAt(),
                e.getUpdatedAt()
        );
    }

    public static CustomerPaymentStatusHistoryResponse toAccountHistoryResponse(CustomerPaymentStatusHistoryEntity e) {
        return new CustomerPaymentStatusHistoryResponse(
                e.getId(),
                e.getOrganizationId(),
                e.getCustomerId(),
                e.getFromStatus(),
                e.getToStatus(),
                e.getTriggerType(),
                e.getPaymentId(),
                e.getDunningRecordId(),
                e.getReason(),
                e.getActorUserId(),
                e.getActorIdentity(),
                e.getCreatedAt()
        );
    }

    public static CustomerPaymentAccountResponse toCustomerAccountResponse(
            CustomerPaymentAccountEntity e,
            long suspendedCount,
            long pastDueCount,
            List<CustomerPaymentStatusHistoryEntity> history
    ) {
        return new CustomerPaymentAccountResponse(
                e.getId(),
                e.getOrganizationId(),
                e.getCustomerId(),
                e.getPaymentStatus(),
                e.getActiveDunningCount(),
                suspendedCount,
                pastDueCount,
                e.isManualSuspensionHold(),
                e.getSuspensionReason(),
                e.getPastDueSince(),
                e.getSuspendedAt(),
                e.getReactivatedAt(),
                e.getLastPaymentFailureAt(),
                e.getLastPaymentSucceededAt(),
                e.getUpdatedAt(),
                history.stream().map(PaymentMapper::toAccountHistoryResponse).toList()
        );
    }
}
