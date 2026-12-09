package com.meterflow.payments.application;

import com.meterflow.credits.api.CreditQueryApi;
import com.meterflow.credits.api.InvoiceCreditSummaryResponse;
import com.meterflow.invoicing.api.InvoiceQueryApi;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.payments.api.AccountPaymentStatusChangedEvent;
import com.meterflow.payments.api.AccountStatusTriggerType;
import com.meterflow.payments.api.CustomerPaymentAccountStatus;
import com.meterflow.payments.api.DunningHistoryEventType;
import com.meterflow.payments.api.DunningResolvedEvent;
import com.meterflow.payments.api.DunningState;
import com.meterflow.payments.api.InvoicePaymentSummaryResponse;
import com.meterflow.payments.api.PaymentRetryStatus;
import com.meterflow.payments.api.PaymentStatus;
import com.meterflow.payments.domain.AccountStandingEvaluator;
import com.meterflow.payments.domain.DunningStateMachine;
import com.meterflow.payments.domain.InvoicePayableCalculator;
import com.meterflow.payments.infrastructure.persistence.CustomerPaymentAccountEntity;
import com.meterflow.payments.infrastructure.persistence.CustomerPaymentAccountJpaRepository;
import com.meterflow.payments.infrastructure.persistence.CustomerPaymentStatusHistoryEntity;
import com.meterflow.payments.infrastructure.persistence.CustomerPaymentStatusHistoryJpaRepository;
import com.meterflow.payments.infrastructure.persistence.DunningHistoryEntity;
import com.meterflow.payments.infrastructure.persistence.DunningHistoryJpaRepository;
import com.meterflow.payments.infrastructure.persistence.DunningRecordEntity;
import com.meterflow.payments.infrastructure.persistence.DunningRecordJpaRepository;
import com.meterflow.payments.infrastructure.persistence.InvoicePaymentStatusEntity;
import com.meterflow.payments.infrastructure.persistence.InvoicePaymentStatusJpaRepository;
import com.meterflow.payments.infrastructure.persistence.JdbcPaymentsLockHelper;
import com.meterflow.payments.infrastructure.persistence.PaymentJpaRepository;
import com.meterflow.payments.infrastructure.persistence.PaymentRetryEntity;
import com.meterflow.payments.infrastructure.persistence.PaymentRetryJpaRepository;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.OutboxCommand;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.subscription.api.SubscriptionDunningApi;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Coordinates atomic synchronization of customer payment account standing, conservative
 * subscription reactivation checks, and invoice operational settlement projections without
 * mutating finalized invoice records.
 */
@Service
public class CustomerAccountStandingCoordinator {

    private final CustomerPaymentAccountJpaRepository accountRepository;
    private final CustomerPaymentStatusHistoryJpaRepository accountHistoryRepository;
    private final DunningRecordJpaRepository dunningRepository;
    private final PaymentRetryJpaRepository retryRepository;
    private final DunningHistoryJpaRepository dunningHistoryRepository;
    private final InvoicePaymentStatusJpaRepository invoicePaymentStatusRepository;
    private final PaymentJpaRepository paymentRepository;
    private final JdbcPaymentsLockHelper lockHelper;
    private final InvoiceQueryApi invoiceQueryApi;
    private final CreditQueryApi creditQueryApi;
    private final SubscriptionDunningApi subscriptionDunningApi;
    private final InvoicePayableCalculator payableCalculator;
    private final AccountStandingEvaluator standingEvaluator;
    private final DunningStateMachine dunningStateMachine;
    private final ApplicationEventPublisher eventPublisher;
    private final OutboxWriter outboxWriter;
    private final AuditRecorder auditRecorder;
    private final PaymentMetrics metrics;
    private final ClockProvider clockProvider;

    public CustomerAccountStandingCoordinator(
            CustomerPaymentAccountJpaRepository accountRepository,
            CustomerPaymentStatusHistoryJpaRepository accountHistoryRepository,
            DunningRecordJpaRepository dunningRepository,
            PaymentRetryJpaRepository retryRepository,
            DunningHistoryJpaRepository dunningHistoryRepository,
            InvoicePaymentStatusJpaRepository invoicePaymentStatusRepository,
            PaymentJpaRepository paymentRepository,
            JdbcPaymentsLockHelper lockHelper,
            InvoiceQueryApi invoiceQueryApi,
            CreditQueryApi creditQueryApi,
            SubscriptionDunningApi subscriptionDunningApi,
            InvoicePayableCalculator payableCalculator,
            AccountStandingEvaluator standingEvaluator,
            DunningStateMachine dunningStateMachine,
            ApplicationEventPublisher eventPublisher,
            OutboxWriter outboxWriter,
            AuditRecorder auditRecorder,
            PaymentMetrics metrics,
            ClockProvider clockProvider
    ) {
        this.accountRepository = accountRepository;
        this.accountHistoryRepository = accountHistoryRepository;
        this.dunningRepository = dunningRepository;
        this.retryRepository = retryRepository;
        this.dunningHistoryRepository = dunningHistoryRepository;
        this.invoicePaymentStatusRepository = invoicePaymentStatusRepository;
        this.paymentRepository = paymentRepository;
        this.lockHelper = lockHelper;
        this.invoiceQueryApi = invoiceQueryApi;
        this.creditQueryApi = creditQueryApi;
        this.subscriptionDunningApi = subscriptionDunningApi;
        this.payableCalculator = payableCalculator;
        this.standingEvaluator = standingEvaluator;
        this.dunningStateMachine = dunningStateMachine;
        this.eventPublisher = eventPublisher;
        this.outboxWriter = outboxWriter;
        this.auditRecorder = auditRecorder;
        this.metrics = metrics;
        this.clockProvider = clockProvider;
    }

    @Transactional
    public InvoicePaymentStatusEntity ensureAndSyncInvoiceStatusLocked(
            InvoiceResponse invoice,
            UUID latestPaymentId,
            PaymentStatus latestPaymentStatus,
            Instant now
    ) {
        CreditSlice creditSlice = resolveCreditSlice(invoice);
        BigDecimal settledPaid = paymentRepository.sumSettledAmountForInvoice(invoice.organizationId(), invoice.id());
        Optional<DunningRecordEntity> openDunning = dunningRepository.findOpenForUpdateByInvoice(
                invoice.organizationId(), invoice.id());
        DunningState activeDunningState = openDunning.map(DunningRecordEntity::getState).orElse(null);

        InvoicePayableCalculator.PayableSnapshot initialSnapshot = payableCalculator.computePayable(
                invoice.grandTotalAmount(),
                creditSlice.remainingAfterCredits(),
                settledPaid,
                invoice.currency(),
                activeDunningState
        );

        lockHelper.ensureInvoicePaymentStatusExists(
                invoice.id(),
                invoice.organizationId(),
                invoice.customerId(),
                invoice.subscriptionId(),
                invoice.currency().name(),
                initialSnapshot.grandTotal().amount(),
                initialSnapshot.netPayableAfterCredits().amount(),
                initialSnapshot.paymentStatus().name(),
                invoice.dueDate() != null ? invoice.dueDate() : now,
                now
        );

        InvoicePaymentStatusEntity statusEntity = invoicePaymentStatusRepository
                .findForUpdateByInvoiceIdAndOrganizationId(invoice.id(), invoice.organizationId())
                .orElseThrow();

        // Recompute under lock with latest settled sum
        BigDecimal lockedSettledPaid = paymentRepository.sumSettledAmountForInvoice(
                invoice.organizationId(), invoice.id());
        InvoicePayableCalculator.PayableSnapshot snapshot = payableCalculator.computePayable(
                invoice.grandTotalAmount(),
                creditSlice.remainingAfterCredits(),
                lockedSettledPaid,
                invoice.currency(),
                activeDunningState
        );

        Instant paidAt = snapshot.outstanding().isZero()
                ? (statusEntity.getPaidAt() != null ? statusEntity.getPaidAt() : now)
                : null;

        statusEntity.applyRecomputedState(
                snapshot.netPayableAfterCredits().amount(),
                snapshot.settledPaid().amount(),
                snapshot.outstanding().amount(),
                snapshot.paymentStatus(),
                latestPaymentId,
                latestPaymentStatus,
                paidAt,
                now
        );
        return invoicePaymentStatusRepository.saveAndFlush(statusEntity);
    }

    @Transactional
    public Optional<InvoicePaymentSummaryResponse> syncInvoiceByCreditChange(
            UUID organizationId,
            UUID invoiceId,
            String reason
    ) {
        Optional<InvoiceResponse> invOpt = invoiceQueryApi.findInvoice(organizationId, invoiceId);
        if (invOpt.isEmpty() || invOpt.get().status() != InvoiceStatus.FINALIZED) {
            return Optional.empty();
        }
        Instant now = clockProvider.now();
        InvoiceResponse invoice = invOpt.get();
        InvoicePaymentStatusEntity synced = ensureAndSyncInvoiceStatusLocked(invoice, null, null, now);

        if (synced.getOutstandingAmount().compareTo(BigDecimal.ZERO) == 0) {
            Optional<DunningRecordEntity> openDunning = dunningRepository.findOpenForUpdateByInvoice(
                    organizationId, invoiceId);
            if (openDunning.isPresent()) {
                recoverDunningRecord(
                        openDunning.get(),
                        null,
                        DunningHistoryEventType.CREDIT_RECOVERY,
                        AccountStatusTriggerType.CREDITS_SETTLED,
                        reason != null ? reason : "Invoice balance settled via credits or credit note.",
                        null,
                        "SYSTEM_CREDIT_SYNC",
                        now
                );
                synced = ensureAndSyncInvoiceStatusLocked(invoice, null, null, now);
            }
        }
        CreditSlice slice = resolveCreditSlice(invoice);
        return Optional.of(PaymentMapper.toInvoiceSummaryResponse(
                synced, slice.appliedCreditTotal(), slice.receivableReductionCnTotal()));
    }

    @Transactional
    public CustomerPaymentAccountEntity reconcileAccountStanding(
            UUID organizationId,
            UUID customerId,
            boolean newManualHoldValue,
            boolean updateManualHoldFlag,
            AccountStatusTriggerType triggerType,
            UUID paymentId,
            UUID dunningRecordId,
            String reason,
            UUID actorUserId,
            String actorIdentity,
            Instant now
    ) {
        lockHelper.ensureCustomerPaymentAccountExists(organizationId, customerId, now);
        CustomerPaymentAccountEntity account = accountRepository.findForUpdate(organizationId, customerId)
                .orElseThrow();

        boolean effectiveHold = updateManualHoldFlag ? newManualHoldValue : account.isManualSuspensionHold();
        List<DunningRecordEntity> openDunnings = dunningRepository.findOpenByCustomer(organizationId, customerId);
        List<DunningState> openStates = openDunnings.stream().map(DunningRecordEntity::getState).toList();

        CustomerPaymentAccountStatus fromStatus = account.getPaymentStatus();
        CustomerPaymentAccountStatus targetStatus = standingEvaluator.evaluateTargetStatus(effectiveHold, openStates);

        if (triggerType == AccountStatusTriggerType.PAYMENT_FAILED || triggerType == AccountStatusTriggerType.DUNNING_EXHAUSTED) {
            account.recordPaymentFailure(now);
        } else if (triggerType == AccountStatusTriggerType.PAYMENT_SUCCEEDED) {
            account.recordPaymentSuccess(now);
        }

        account.updateStanding(targetStatus, openDunnings.size(), effectiveHold, reason, now);
        accountRepository.saveAndFlush(account);

        if (fromStatus != targetStatus) {
            recordAccountHistoryAndEmit(
                    account, fromStatus, targetStatus, triggerType, paymentId, dunningRecordId,
                    reason, actorUserId, actorIdentity, now
            );
        }
        return account;
    }

    @Transactional
    public void recoverDunningRecord(
            DunningRecordEntity dunning,
            UUID settlingPaymentId,
            DunningHistoryEventType historyEventType,
            AccountStatusTriggerType accountTrigger,
            String reason,
            UUID actorUserId,
            String actorIdentity,
            Instant now
    ) {
        DunningState fromState = dunning.getState();
        if (!fromState.isUnresolved()) {
            return;
        }
        dunningStateMachine.assertTransitionAllowed(fromState, DunningState.RECOVERED);

        List<PaymentRetryEntity> scheduledRetries = retryRepository
                .findByDunningRecordIdAndStatusOrderByRetryDayOffsetAsc(
                        dunning.getId(), PaymentRetryStatus.SCHEDULED);
        for (PaymentRetryEntity retry : scheduledRetries) {
            retry.markCancelled(reason, now);
            retryRepository.saveAndFlush(retry);
            recordDunningHistory(
                    dunning, DunningHistoryEventType.RETRY_CANCELLED.name(),
                    fromState.name(), fromState.name(), retry.getRetryDayOffset(),
                    settlingPaymentId, null, actorUserId, actorIdentity,
                    "Cancelled scheduled Day " + retry.getRetryDayOffset() + " retry upon recovery",
                    Map.of("retryId", retry.getId().toString()), now
            );
        }

        dunning.markRecovered(settlingPaymentId, reason, now);
        dunningRepository.saveAndFlush(dunning);

        recordDunningHistory(
                dunning, historyEventType.name(),
                fromState.name(), DunningState.RECOVERED.name(), null,
                settlingPaymentId, null, actorUserId, actorIdentity, reason, Map.of(), now
        );

        CustomerPaymentAccountEntity account = reconcileAccountStanding(
                dunning.getOrganizationId(),
                dunning.getCustomerId(),
                false,
                false,
                accountTrigger,
                settlingPaymentId,
                dunning.getId(),
                reason,
                actorUserId,
                actorIdentity,
                now
        );

        // Conservative reactivation check: only reactivate subscriptions if customer account
        // has NO remaining unresolved dunning holds and NO manual suspension hold!
        List<DunningRecordEntity> remainingOpen = dunningRepository.findOpenByCustomer(
                dunning.getOrganizationId(), dunning.getCustomerId());
        Set<UUID> blockedSubIds = remainingOpen.stream()
                .map(DunningRecordEntity::getSubscriptionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (account.getPaymentStatus() == CustomerPaymentAccountStatus.ACTIVE && remainingOpen.isEmpty()) {
            subscriptionDunningApi.reactivateCustomerSubscriptionsFromDunning(
                    dunning.getOrganizationId(),
                    dunning.getCustomerId(),
                    blockedSubIds,
                    actorUserId,
                    actorIdentity,
                    reason
            );
        }

        metrics.recordDunningRecovered();

        DunningResolvedEvent resolvedEvent = new DunningResolvedEvent(
                UuidV7Generator.next(),
                dunning.getId(),
                dunning.getOrganizationId(),
                dunning.getCustomerId(),
                dunning.getInvoiceId(),
                dunning.getSubscriptionId(),
                settlingPaymentId != null ? settlingPaymentId : dunning.getPaymentId(),
                fromState,
                DunningState.RECOVERED,
                dunning.getOriginalDueAmount(),
                dunning.getCurrency(),
                reason,
                now
        );
        eventPublisher.publishEvent(resolvedEvent);
        outboxWriter.enqueue(new OutboxCommand(
                "DUNNING",
                dunning.getId(),
                "dunning.recovered",
                Map.of(
                        "dunningRecordId", dunning.getId().toString(),
                        "organizationId", dunning.getOrganizationId().toString(),
                        "customerId", dunning.getCustomerId().toString(),
                        "invoiceId", dunning.getInvoiceId().toString(),
                        "fromState", fromState.name(),
                        "toState", DunningState.RECOVERED.name(),
                        "accountStatus", account.getPaymentStatus().name()
                )
        ));
    }

    public void recordDunningHistory(
            DunningRecordEntity dunning,
            String eventType,
            String fromState,
            String toState,
            Integer retryDayOffset,
            UUID paymentId,
            UUID attemptId,
            UUID actorUserId,
            String actorIdentity,
            String reason,
            Map<String, Object> metadata,
            Instant now
    ) {
        dunningHistoryRepository.saveAndFlush(new DunningHistoryEntity(
                UuidV7Generator.next(),
                dunning.getOrganizationId(),
                dunning.getId(),
                eventType,
                fromState,
                toState,
                retryDayOffset,
                paymentId,
                attemptId,
                actorUserId,
                actorIdentity != null && !actorIdentity.isBlank() ? actorIdentity : "SYSTEM",
                reason,
                metadata != null ? metadata : Map.of(),
                now
        ));
    }

    public CreditSlice resolveCreditSlice(InvoiceResponse invoice) {
        Optional<InvoiceCreditSummaryResponse> opt = creditQueryApi.findInvoiceCreditSummary(
                invoice.organizationId(), invoice.id());
        if (opt.isEmpty()) {
            BigDecimal zero = BigDecimal.ZERO.setScale(invoice.currency().minorUnitScale());
            return new CreditSlice(zero, zero, invoice.grandTotalAmount());
        }
        InvoiceCreditSummaryResponse summary = opt.get();
        return new CreditSlice(
                summary.appliedCreditTotalAmount(),
                summary.receivableReductionCreditNoteAmount(),
                summary.remainingOutstandingAmount()
        );
    }

    private void recordAccountHistoryAndEmit(
            CustomerPaymentAccountEntity account,
            CustomerPaymentAccountStatus fromStatus,
            CustomerPaymentAccountStatus toStatus,
            AccountStatusTriggerType triggerType,
            UUID paymentId,
            UUID dunningRecordId,
            String reason,
            UUID actorUserId,
            String actorIdentity,
            Instant now
    ) {
        String safeActor = actorIdentity != null && !actorIdentity.isBlank() ? actorIdentity : "SYSTEM_DUNNING";
        accountHistoryRepository.saveAndFlush(new CustomerPaymentStatusHistoryEntity(
                UuidV7Generator.next(),
                account.getOrganizationId(),
                account.getCustomerId(),
                account.getId(),
                fromStatus,
                toStatus,
                triggerType,
                paymentId,
                dunningRecordId,
                reason,
                actorUserId,
                safeActor,
                now
        ));

        auditRecorder.record(new AuditEventCommand(
                actorUserId,
                actorUserId != null ? "USER" : "SYSTEM",
                account.getOrganizationId(),
                "CUSTOMER_PAYMENT_ACCOUNT_STATUS_CHANGED",
                "CUSTOMER_PAYMENT_ACCOUNT",
                account.getId(),
                Map.of(
                        "customerId", account.getCustomerId().toString(),
                        "fromStatus", fromStatus.name(),
                        "toStatus", toStatus.name(),
                        "triggerType", triggerType.name()
                ),
                null
        ));

        if (toStatus == CustomerPaymentAccountStatus.ACTIVE && fromStatus != CustomerPaymentAccountStatus.ACTIVE) {
            metrics.recordAccountReactivated();
        }

        UUID eventId = UuidV7Generator.next();
        eventPublisher.publishEvent(new AccountPaymentStatusChangedEvent(
                eventId,
                account.getOrganizationId(),
                account.getCustomerId(),
                fromStatus,
                toStatus,
                triggerType,
                paymentId,
                dunningRecordId,
                reason,
                now
        ));
        Map<String, Object> outboxPayload = new LinkedHashMap<>();
        outboxPayload.put("eventId", eventId.toString());
        outboxPayload.put("organizationId", account.getOrganizationId().toString());
        outboxPayload.put("customerId", account.getCustomerId().toString());
        outboxPayload.put("fromStatus", fromStatus.name());
        outboxPayload.put("toStatus", toStatus.name());
        outboxPayload.put("triggerType", triggerType.name());
        if (reason != null) {
            outboxPayload.put("reason", reason);
        }
        outboxWriter.enqueue(new OutboxCommand(
                "CUSTOMER_PAYMENT_ACCOUNT",
                account.getId(),
                "account.payment_status_changed",
                outboxPayload
        ));
    }

    public record CreditSlice(
            BigDecimal appliedCreditTotal,
            BigDecimal receivableReductionCnTotal,
            BigDecimal remainingAfterCredits
    ) {
    }
}
