package com.meterflow.payments.application;

import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.payments.api.AccountStatusTriggerType;
import com.meterflow.payments.api.CustomerPaymentAccountResponse;
import com.meterflow.payments.api.CustomerPaymentAccountStatus;
import com.meterflow.payments.api.DunningBatchResultResponse;
import com.meterflow.payments.api.DunningHistoryEventType;
import com.meterflow.payments.api.DunningRecordResponse;
import com.meterflow.payments.api.DunningResolvedEvent;
import com.meterflow.payments.api.DunningState;
import com.meterflow.payments.api.PaymentRetryStatus;
import com.meterflow.payments.domain.DunningStateMachine;
import com.meterflow.payments.domain.PaymentErrorCode;
import com.meterflow.payments.domain.PaymentException;
import com.meterflow.payments.infrastructure.persistence.CustomerPaymentAccountEntity;
import com.meterflow.payments.infrastructure.persistence.CustomerPaymentAccountJpaRepository;
import com.meterflow.payments.infrastructure.persistence.CustomerPaymentStatusHistoryJpaRepository;
import com.meterflow.payments.infrastructure.persistence.DunningHistoryJpaRepository;
import com.meterflow.payments.infrastructure.persistence.DunningRecordEntity;
import com.meterflow.payments.infrastructure.persistence.DunningRecordJpaRepository;
import com.meterflow.payments.infrastructure.persistence.InvoicePaymentStatusEntity;
import com.meterflow.payments.infrastructure.persistence.InvoicePaymentStatusJpaRepository;
import com.meterflow.payments.infrastructure.persistence.PaymentRetryEntity;
import com.meterflow.payments.infrastructure.persistence.PaymentRetryJpaRepository;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.OutboxCommand;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.subscription.api.SubscriptionDunningApi;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Manages dunning queries, due retry batch sweeps (system & org-scoped), write-offs,
 * manual suspension holds, and conservative customer reactivation.
 */
@Service
public class DunningService {

    private final PaymentOrganizationContextResolver contextResolver;
    private final DunningRecordJpaRepository dunningRepository;
    private final PaymentRetryJpaRepository retryRepository;
    private final DunningHistoryJpaRepository historyRepository;
    private final CustomerPaymentAccountJpaRepository accountRepository;
    private final CustomerPaymentStatusHistoryJpaRepository accountHistoryRepository;
    private final InvoicePaymentStatusJpaRepository invoicePaymentStatusRepository;
    private final CustomerAccountStandingCoordinator standingCoordinator;
    private final SingleDunningRetryExecutor singleRetryExecutor;
    private final PaymentExecutionService paymentExecutionService;
    private final DunningStateMachine dunningStateMachine;
    private final SubscriptionDunningApi subscriptionDunningApi;
    private final AuditRecorder auditRecorder;
    private final OutboxWriter outboxWriter;
    private final ApplicationEventPublisher eventPublisher;
    private final ClockProvider clockProvider;
    private final MeterFlowPaymentProperties properties;

    public DunningService(
            PaymentOrganizationContextResolver contextResolver,
            DunningRecordJpaRepository dunningRepository,
            PaymentRetryJpaRepository retryRepository,
            DunningHistoryJpaRepository historyRepository,
            CustomerPaymentAccountJpaRepository accountRepository,
            CustomerPaymentStatusHistoryJpaRepository accountHistoryRepository,
            InvoicePaymentStatusJpaRepository invoicePaymentStatusRepository,
            CustomerAccountStandingCoordinator standingCoordinator,
            SingleDunningRetryExecutor singleRetryExecutor,
            PaymentExecutionService paymentExecutionService,
            DunningStateMachine dunningStateMachine,
            SubscriptionDunningApi subscriptionDunningApi,
            AuditRecorder auditRecorder,
            OutboxWriter outboxWriter,
            ApplicationEventPublisher eventPublisher,
            ClockProvider clockProvider,
            MeterFlowPaymentProperties properties
    ) {
        this.contextResolver = contextResolver;
        this.dunningRepository = dunningRepository;
        this.retryRepository = retryRepository;
        this.historyRepository = historyRepository;
        this.accountRepository = accountRepository;
        this.accountHistoryRepository = accountHistoryRepository;
        this.invoicePaymentStatusRepository = invoicePaymentStatusRepository;
        this.standingCoordinator = standingCoordinator;
        this.singleRetryExecutor = singleRetryExecutor;
        this.paymentExecutionService = paymentExecutionService;
        this.dunningStateMachine = dunningStateMachine;
        this.subscriptionDunningApi = subscriptionDunningApi;
        this.auditRecorder = auditRecorder;
        this.outboxWriter = outboxWriter;
        this.eventPublisher = eventPublisher;
        this.clockProvider = clockProvider;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public PagedResponse<DunningRecordResponse> listDunningRecords(
            String orgHeader,
            UUID customerId,
            UUID invoiceId,
            DunningState state,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<DunningRecordEntity> rows = dunningRepository.searchDunning(
                tenant.organizationId(), customerId, invoiceId, state, pageable);
        return PagedResponse.from(rows.map(this::toDetailedDunningResponse));
    }

    @Transactional(readOnly = true)
    public DunningRecordResponse getDunningRecord(String orgHeader, UUID dunningId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        DunningRecordEntity entity = dunningRepository.findByIdAndOrganizationId(dunningId, tenant.organizationId())
                .orElseThrow(() -> new PaymentException(
                        PaymentErrorCode.DUNNING_RECORD_NOT_FOUND, "Dunning record " + dunningId + " not found."));
        return toDetailedDunningResponse(entity);
    }

    @Transactional(readOnly = true)
    public CustomerPaymentAccountResponse getCustomerAccount(String orgHeader, UUID customerId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        return paymentExecutionService.getCustomerPaymentAccount(tenant.organizationId(), customerId);
    }

    @Transactional
    public CustomerPaymentAccountResponse placeManualSuspensionHold(
            String orgHeader,
            UUID customerId,
            String reason,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        Instant now = clockProvider.now();
        CustomerPaymentAccountEntity account = standingCoordinator.reconcileAccountStanding(
                tenant.organizationId(),
                customerId,
                true,
                true,
                AccountStatusTriggerType.ADMIN_HOLD,
                null,
                null,
                reason,
                tenant.actorUserId(),
                tenant.actorEmail(),
                now
        );
        subscriptionDunningApi.suspendCustomerSubscriptionsForNonPayment(
                tenant.organizationId(), customerId, tenant.actorUserId(), tenant.actorEmail(), reason);
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "CUSTOMER_PAYMENT_HOLD_PLACED", "CUSTOMER_PAYMENT_ACCOUNT", account.getId(),
                Map.of("customerId", customerId.toString(), "reason", reason), clientIp
        ));
        return paymentExecutionService.getCustomerPaymentAccount(tenant.organizationId(), customerId);
    }

    @Transactional
    public CustomerPaymentAccountResponse releaseManualSuspensionHold(
            String orgHeader,
            UUID customerId,
            String reason,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        Instant now = clockProvider.now();
        List<DunningRecordEntity> open = dunningRepository.findOpenByCustomer(tenant.organizationId(), customerId);
        if (!open.isEmpty()) {
            throw new PaymentException(
                    PaymentErrorCode.REACTIVATION_BLOCKED,
                    "Cannot reactivate customer account while " + open.size() + " unresolved dunning record(s) remain."
            );
        }
        CustomerPaymentAccountEntity account = standingCoordinator.reconcileAccountStanding(
                tenant.organizationId(),
                customerId,
                false,
                true,
                AccountStatusTriggerType.ADMIN_RELEASE,
                null,
                null,
                reason,
                tenant.actorUserId(),
                tenant.actorEmail(),
                now
        );
        if (account.getPaymentStatus() == CustomerPaymentAccountStatus.ACTIVE) {
            subscriptionDunningApi.reactivateCustomerSubscriptionsFromDunning(
                    tenant.organizationId(), customerId, Set.of(),
                    tenant.actorUserId(), tenant.actorEmail(), reason);
        }
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "CUSTOMER_PAYMENT_HOLD_RELEASED", "CUSTOMER_PAYMENT_ACCOUNT", account.getId(),
                Map.of("customerId", customerId.toString(), "reason", reason), clientIp
        ));
        return paymentExecutionService.getCustomerPaymentAccount(tenant.organizationId(), customerId);
    }

    @Transactional
    public DunningRecordResponse writeOffDunning(
            String orgHeader,
            UUID dunningId,
            String reason,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        Instant now = clockProvider.now();
        DunningRecordEntity dunning = dunningRepository
                .findForUpdateByIdAndOrganizationId(dunningId, tenant.organizationId())
                .orElseThrow(() -> new PaymentException(
                        PaymentErrorCode.DUNNING_RECORD_NOT_FOUND, "Dunning record " + dunningId + " not found."));

        DunningState prevState = dunning.getState();
        dunningStateMachine.assertTransitionAllowed(prevState, DunningState.WRITTEN_OFF);

        for (PaymentRetryEntity retry : retryRepository.findByDunningRecordIdAndStatusOrderByRetryDayOffsetAsc(
                dunningId, PaymentRetryStatus.SCHEDULED)) {
            retry.markCancelled("Cancelled on dunning write-off: " + reason, now);
            retryRepository.saveAndFlush(retry);
        }

        dunning.markWrittenOff(reason, now);
        dunningRepository.saveAndFlush(dunning);

        standingCoordinator.recordDunningHistory(
                dunning, DunningHistoryEventType.WRITTEN_OFF.name(),
                prevState.name(), DunningState.WRITTEN_OFF.name(), null,
                dunning.getPaymentId(), null, tenant.actorUserId(), tenant.actorEmail(),
                reason, Map.of(), now
        );

        CustomerPaymentAccountEntity account = standingCoordinator.reconcileAccountStanding(
                dunning.getOrganizationId(),
                dunning.getCustomerId(),
                false,
                false,
                AccountStatusTriggerType.RECONCILIATION,
                dunning.getPaymentId(),
                dunning.getId(),
                "Dunning written off: " + reason,
                tenant.actorUserId(),
                tenant.actorEmail(),
                now
        );

        eventPublisher.publishEvent(new DunningResolvedEvent(
                UuidV7Generator.next(), dunning.getId(), dunning.getOrganizationId(), dunning.getCustomerId(),
                dunning.getInvoiceId(), dunning.getSubscriptionId(), dunning.getPaymentId(),
                prevState, DunningState.WRITTEN_OFF, dunning.getOriginalDueAmount(),
                dunning.getCurrency(), reason, now
        ));
        outboxWriter.enqueue(new OutboxCommand(
                "DUNNING", dunning.getId(), "dunning.written_off",
                Map.of("dunningRecordId", dunning.getId().toString(), "accountStatus", account.getPaymentStatus().name())
        ));
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "DUNNING_WRITTEN_OFF", "DUNNING", dunning.getId(), Map.of("reason", reason), clientIp
        ));

        return toDetailedDunningResponse(dunning);
    }

    /**
     * Executes scheduled Day 1 / Day 3 / Day 7 retries for the authenticated organization only.
     */
    public DunningBatchResultResponse runDueRetriesForTenant(String orgHeader) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        Instant now = clockProvider.now();
        int batchSize = (properties.dunning() != null) ? properties.dunning().schedulerBatchSize() : 50;
        List<UUID> orgDueIds = retryRepository.findDueScheduledRetryIdsForOrganization(
                tenant.organizationId(), now, batchSize);
        if (orgDueIds.isEmpty()) {
            return new DunningBatchResultResponse(0, 0, 0, 0, 0, 0, now);
        }
        return executeDueRetryBatch(orgDueIds, tenant.actorUserId(), tenant.actorEmail(), now);
    }

    /**
     * Global bounded scheduler sweep invoked by {@link DunningRetryScheduler}.
     */
    public DunningBatchResultResponse runDueRetriesGlobally() {
        Instant now = clockProvider.now();
        int batchSize = (properties.dunning() != null) ? properties.dunning().schedulerBatchSize() : 50;
        List<UUID> dueIds = retryRepository.findDueScheduledRetryIds(now, batchSize);
        if (dueIds.isEmpty()) {
            return new DunningBatchResultResponse(0, 0, 0, 0, 0, 0, now);
        }
        return executeDueRetryBatch(dueIds, null, "SYSTEM_DUNNING_SCHEDULER", now);
    }

    private DunningBatchResultResponse executeDueRetryBatch(
            List<UUID> retryIds,
            UUID actorUserId,
            String actorIdentity,
            Instant now
    ) {
        int executed = 0;
        int recovered = 0;
        int failed = 0;
        int suspended = 0;
        int skipped = 0;

        for (UUID retryId : retryIds) {
            SingleDunningRetryExecutor.ExecutionOutcome outcome =
                    singleRetryExecutor.processSingleDueRetry(retryId, actorUserId, actorIdentity);
            switch (outcome) {
                case RECOVERED -> { executed++; recovered++; }
                case FAILED_RETRY -> { executed++; failed++; }
                case SUSPENDED -> { executed++; suspended++; }
                case SETTLED_BEFORE_CHARGE, SKIPPED -> skipped++;
            }
        }
        return new DunningBatchResultResponse(
                retryIds.size(), executed, recovered, failed, suspended, skipped, now);
    }

    private DunningRecordResponse toDetailedDunningResponse(DunningRecordEntity entity) {
        BigDecimal currentOutstanding = invoicePaymentStatusRepository
                .findByInvoiceIdAndOrganizationId(entity.getInvoiceId(), entity.getOrganizationId())
                .map(InvoicePaymentStatusEntity::getOutstandingAmount)
                .orElse(entity.getState().isUnresolved() ? entity.getOriginalDueAmount() : BigDecimal.ZERO);
        return PaymentMapper.toDunningResponse(
                entity,
                currentOutstanding,
                retryRepository.findByDunningRecordIdOrderByRetryDayOffsetAsc(entity.getId()),
                historyRepository.findByDunningRecordIdOrderByCreatedAtDescIdDesc(entity.getId())
        );
    }
}
