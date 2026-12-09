package com.meterflow.payments.application;

import com.meterflow.credits.api.CreditQueryApi;
import com.meterflow.invoicing.api.InvoiceQueryApi;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.payments.api.AccountStatusTriggerType;
import com.meterflow.payments.api.CustomerPaymentAccountStatus;
import com.meterflow.payments.api.DunningEscalatedEvent;
import com.meterflow.payments.api.DunningHistoryEventType;
import com.meterflow.payments.api.DunningRetryExecutedEvent;
import com.meterflow.payments.api.DunningRetryScheduledEvent;
import com.meterflow.payments.api.DunningState;
import com.meterflow.payments.api.InitiatePaymentRequest;
import com.meterflow.payments.api.PaymentAttemptStatus;
import com.meterflow.payments.api.PaymentAttemptTriggerSource;
import com.meterflow.payments.api.PaymentFailedEvent;
import com.meterflow.payments.api.PaymentInitiatedEvent;
import com.meterflow.payments.api.PaymentInitiationSource;
import com.meterflow.payments.api.PaymentProviderOutcome;
import com.meterflow.payments.api.PaymentResponse;
import com.meterflow.payments.api.PaymentRetryStatus;
import com.meterflow.payments.api.PaymentStatus;
import com.meterflow.payments.api.PaymentSucceededEvent;
import com.meterflow.payments.api.ProviderChargeCommand;
import com.meterflow.payments.api.ProviderChargeResult;
import com.meterflow.payments.domain.DunningSchedulePolicy;
import com.meterflow.payments.domain.DunningStateMachine;
import com.meterflow.payments.domain.InvoicePayableCalculator;
import com.meterflow.payments.domain.PaymentErrorCode;
import com.meterflow.payments.domain.PaymentException;
import com.meterflow.payments.domain.PaymentStateMachine;
import com.meterflow.payments.domain.TokenSanitizer;
import com.meterflow.payments.infrastructure.persistence.CustomerPaymentAccountEntity;
import com.meterflow.payments.infrastructure.persistence.DunningRecordEntity;
import com.meterflow.payments.infrastructure.persistence.DunningRecordJpaRepository;
import com.meterflow.payments.infrastructure.persistence.InvoicePaymentStatusEntity;
import com.meterflow.payments.infrastructure.persistence.PaymentAttemptEntity;
import com.meterflow.payments.infrastructure.persistence.PaymentAttemptJpaRepository;
import com.meterflow.payments.infrastructure.persistence.PaymentEntity;
import com.meterflow.payments.infrastructure.persistence.PaymentJpaRepository;
import com.meterflow.payments.infrastructure.persistence.PaymentRetryEntity;
import com.meterflow.payments.infrastructure.persistence.PaymentRetryJpaRepository;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.OutboxCommand;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.domain.Money;
import com.meterflow.subscription.api.SubscriptionDunningApi;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Short-transaction persistence coordinator splitting pre-provider claim (TX1) and
 * post-provider settlement/dunning persistence (TX2) so no database locks or transactions
 * remain open during {@code PaymentProvider.charge(...)}.
 */
@Service
public class PaymentTransactionHelper {

    private static final Set<PaymentStatus> IN_FLIGHT_STATUSES = EnumSet.of(
            PaymentStatus.PENDING,
            PaymentStatus.PROCESSING,
            PaymentStatus.REQUIRES_REVIEW
    );

    private final JdbcTemplate jdbcTemplate;
    private final InvoiceQueryApi invoiceQueryApi;
    private final CreditQueryApi creditQueryApi;
    private final SubscriptionDunningApi subscriptionDunningApi;
    private final PaymentJpaRepository paymentRepository;
    private final PaymentAttemptJpaRepository attemptRepository;
    private final DunningRecordJpaRepository dunningRepository;
    private final PaymentRetryJpaRepository retryRepository;
    private final CustomerAccountStandingCoordinator standingCoordinator;
    private final InvoicePayableCalculator payableCalculator;
    private final PaymentStateMachine paymentStateMachine;
    private final DunningStateMachine dunningStateMachine;
    private final DunningSchedulePolicy dunningSchedulePolicy;
    private final AuditRecorder auditRecorder;
    private final OutboxWriter outboxWriter;
    private final ApplicationEventPublisher eventPublisher;
    private final ClockProvider clockProvider;
    private final PaymentMetrics metrics;
    private final MeterFlowPaymentProperties properties;

    public PaymentTransactionHelper(
            JdbcTemplate jdbcTemplate,
            InvoiceQueryApi invoiceQueryApi,
            CreditQueryApi creditQueryApi,
            SubscriptionDunningApi subscriptionDunningApi,
            PaymentJpaRepository paymentRepository,
            PaymentAttemptJpaRepository attemptRepository,
            DunningRecordJpaRepository dunningRepository,
            PaymentRetryJpaRepository retryRepository,
            CustomerAccountStandingCoordinator standingCoordinator,
            InvoicePayableCalculator payableCalculator,
            PaymentStateMachine paymentStateMachine,
            DunningStateMachine dunningStateMachine,
            DunningSchedulePolicy dunningSchedulePolicy,
            AuditRecorder auditRecorder,
            OutboxWriter outboxWriter,
            ApplicationEventPublisher eventPublisher,
            ClockProvider clockProvider,
            PaymentMetrics metrics,
            MeterFlowPaymentProperties properties
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.invoiceQueryApi = invoiceQueryApi;
        this.creditQueryApi = creditQueryApi;
        this.subscriptionDunningApi = subscriptionDunningApi;
        this.paymentRepository = paymentRepository;
        this.attemptRepository = attemptRepository;
        this.dunningRepository = dunningRepository;
        this.retryRepository = retryRepository;
        this.standingCoordinator = standingCoordinator;
        this.payableCalculator = payableCalculator;
        this.paymentStateMachine = paymentStateMachine;
        this.dunningStateMachine = dunningStateMachine;
        this.dunningSchedulePolicy = dunningSchedulePolicy;
        this.auditRecorder = auditRecorder;
        this.outboxWriter = outboxWriter;
        this.eventPublisher = eventPublisher;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
        this.properties = properties;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PreparePaymentOutcome prepareNewPaymentAttempt(
            UUID organizationId,
            UUID invoiceId,
            InitiatePaymentRequest request,
            PaymentInitiationSource initiationSource,
            PaymentAttemptTriggerSource triggerSource,
            String providerName,
            String idempotencyKey,
            UUID actorUserId,
            String actorRole,
            String actorIdentity,
            String clientIp
    ) {
        Instant now = clockProvider.now();
        String sanitizedKey = sanitizeKey(idempotencyKey);
        String maskedToken = TokenSanitizer.maskToken(request != null ? request.paymentMethodToken() : null);

        if (sanitizedKey != null) {
            jdbcTemplate.queryForObject(
                    "SELECT pg_advisory_xact_lock(hashtext(?))",
                    Object.class,
                    "PAY:" + organizationId + ":" + sanitizedKey
            );
            Optional<PaymentEntity> existingOpt = paymentRepository
                    .findByOrganizationIdAndIdempotencyKey(organizationId, sanitizedKey);
            if (existingOpt.isPresent()) {
                PaymentEntity existing = existingOpt.get();
                verifyIdempotencyFingerprint(existing, invoiceId, request, maskedToken, sanitizedKey);
                List<PaymentAttemptEntity> attempts = attemptRepository.findByPaymentIdOrderByAttemptNumberAsc(existing.getId());
                return PreparePaymentOutcome.ofReplayed(PaymentMapper.toPaymentResponse(existing, attempts));
            }
        }

        InvoiceResponse invoice = invoiceQueryApi.findInvoice(organizationId, invoiceId)
                .orElseThrow(() -> new PaymentException(
                        PaymentErrorCode.INVOICE_NOT_FOUND,
                        "Invoice " + invoiceId + " was not found in the active organization."
                ));

        if (invoice.status() != InvoiceStatus.FINALIZED) {
            throw new PaymentException(
                    PaymentErrorCode.INVOICE_NOT_PAYABLE,
                    "Only FINALIZED invoices can be paid (current status: " + invoice.status() + ")."
            );
        }

        InvoicePaymentStatusEntity statusEntity = standingCoordinator.ensureAndSyncInvoiceStatusLocked(
                invoice, null, null, now);

        Optional<PaymentEntity> inFlight = paymentRepository
                .findFirstByOrganizationIdAndInvoiceIdAndStatusInOrderByCreatedAtDesc(
                        organizationId, invoiceId, IN_FLIGHT_STATUSES);
        if (inFlight.isPresent()) {
            throw new PaymentException(
                    PaymentErrorCode.PAYMENT_ALREADY_IN_FLIGHT,
                    "Payment " + inFlight.get().getId() + " is already " + inFlight.get().getStatus() + " for this invoice."
            );
        }

        Money outstanding = Money.ofNonNegative(statusEntity.getOutstandingAmount(), invoice.currency());
        if (outstanding.isZero() && initiationSource == PaymentInitiationSource.AUTO_FINALIZATION) {
            return PreparePaymentOutcome.ofNothingDue();
        }

        Money chargeAmount = payableCalculator.resolveRequestedChargeAmount(
                request != null ? request.amount() : null,
                request != null ? request.currency() : null,
                outstanding,
                properties.allowPartialPayments()
        );

        UUID paymentId = UuidV7Generator.next();
        PaymentEntity payment = new PaymentEntity(
                paymentId,
                organizationId,
                invoice.customerId(),
                invoiceId,
                invoice.subscriptionId(),
                invoice.currency(),
                chargeAmount.amount(),
                providerName,
                maskedToken,
                initiationSource,
                sanitizedKey,
                now
        );

        paymentStateMachine.assertTransitionAllowed(PaymentStatus.PENDING, PaymentStatus.PROCESSING);
        int attemptNumber = payment.startNextAttempt(chargeAmount.amount(), now);

        try {
            paymentRepository.saveAndFlush(payment);
        } catch (DataIntegrityViolationException ex) {
            throw new PaymentException(
                    PaymentErrorCode.PAYMENT_ALREADY_IN_FLIGHT,
                    "Concurrent payment request detected for invoice " + invoiceId + ".",
                    ex
            );
        }

        UUID attemptId = UuidV7Generator.next();
        String providerIdempotencyKey = paymentId + ":" + attemptNumber;
        PaymentAttemptEntity attempt = new PaymentAttemptEntity(
                attemptId,
                paymentId,
                organizationId,
                invoiceId,
                attemptNumber,
                triggerSource,
                null,
                providerName,
                providerIdempotencyKey,
                now
        );
        attemptRepository.saveAndFlush(attempt);

        auditRecorder.record(new AuditEventCommand(
                actorUserId,
                actorRole,
                organizationId,
                "PAYMENT_INITIATED",
                "PAYMENT",
                paymentId,
                Map.of(
                        "invoiceId", invoiceId.toString(),
                        "amount", chargeAmount.amount().toPlainString(),
                        "currency", invoice.currency().name(),
                        "source", initiationSource.name()
                ),
                clientIp
        ));
        eventPublisher.publishEvent(new PaymentInitiatedEvent(
                UuidV7Generator.next(),
                paymentId,
                attemptId,
                organizationId,
                invoice.customerId(),
                invoiceId,
                invoice.subscriptionId(),
                chargeAmount.amount(),
                invoice.currency(),
                initiationSource,
                now
        ));
        metrics.recordInitiated();

        ProviderChargeCommand command = new ProviderChargeCommand(
                paymentId,
                attemptId,
                organizationId,
                invoice.customerId(),
                invoiceId,
                chargeAmount,
                request != null ? request.paymentMethodToken() : null,
                providerIdempotencyKey,
                attemptNumber,
                null,
                now
        );
        return PreparePaymentOutcome.ofReady(command);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PaymentResponse completePreparedAttempt(
            ProviderChargeCommand command,
            ProviderChargeResult result,
            UUID actorUserId,
            String actorRole,
            String actorIdentity,
            String clientIp
    ) {
        Instant now = clockProvider.now();
        PaymentEntity payment = paymentRepository.findForUpdateByIdAndOrganizationId(
                        command.paymentId(), command.organizationId())
                .orElseThrow(() -> new PaymentException(
                        PaymentErrorCode.PAYMENT_NOT_FOUND, "Payment record missing during completion."));
        PaymentAttemptEntity attempt = attemptRepository.findById(command.attemptId())
                .orElseThrow(() -> new PaymentException(
                        PaymentErrorCode.PAYMENT_NOT_FOUND, "Payment attempt missing during completion."));
        InvoiceResponse invoice = invoiceQueryApi.findInvoice(command.organizationId(), command.invoiceId())
                .orElseThrow(() -> new PaymentException(
                        PaymentErrorCode.INVOICE_NOT_FOUND, "Invoice missing during payment completion."));

        Map<String, Object> cleanMeta = TokenSanitizer.sanitizeMetadata(result.sanitizedMetadata());
        int durationMs = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, result.durationMs()));

        if (result.outcome().isSucceeded()) {
            paymentStateMachine.assertTransitionAllowed(payment.getStatus(), PaymentStatus.SUCCEEDED);
            payment.markSucceeded(result.providerReference(), now);
            attempt.markSucceeded(result.providerReference(), cleanMeta, durationMs, now);
            paymentRepository.saveAndFlush(payment);
            attemptRepository.saveAndFlush(attempt);

            InvoicePaymentStatusEntity statusEntity = standingCoordinator.ensureAndSyncInvoiceStatusLocked(
                    invoice, payment.getId(), PaymentStatus.SUCCEEDED, now);

            Optional<DunningRecordEntity> openDunning = dunningRepository.findOpenForUpdateByInvoice(
                    invoice.organizationId(), invoice.id());
            if (openDunning.isPresent() && statusEntity.getOutstandingAmount().compareTo(BigDecimal.ZERO) == 0) {
                standingCoordinator.recoverDunningRecord(
                        openDunning.get(),
                        payment.getId(),
                        DunningHistoryEventType.MANUAL_RECOVERY,
                        AccountStatusTriggerType.PAYMENT_SUCCEEDED,
                        "Overdue invoice balance paid via payment " + payment.getId(),
                        actorUserId,
                        actorIdentity,
                        now
                );
                standingCoordinator.ensureAndSyncInvoiceStatusLocked(
                        invoice, payment.getId(), PaymentStatus.SUCCEEDED, now);
            } else {
                standingCoordinator.reconcileAccountStanding(
                        invoice.organizationId(),
                        invoice.customerId(),
                        false,
                        false,
                        AccountStatusTriggerType.PAYMENT_SUCCEEDED,
                        payment.getId(),
                        openDunning.map(DunningRecordEntity::getId).orElse(null),
                        "Payment succeeded for invoice " + invoice.id(),
                        actorUserId,
                        actorIdentity,
                        now
                );
            }

            metrics.recordSucceeded();
            emitPaymentSucceeded(payment, attempt, statusEntity.getOutstandingAmount(), actorUserId, actorRole, clientIp, now);
        } else if (result.outcome().isUncertain()) {
            paymentStateMachine.assertTransitionAllowed(payment.getStatus(), PaymentStatus.REQUIRES_REVIEW);
            payment.markRequiresReview(result.responseCode(), result.sanitizedMessage(), result.providerReference(), now);
            attempt.markRequiresReview(
                    result.providerReference(), result.responseCode(), result.sanitizedMessage(),
                    cleanMeta, durationMs, now);
            paymentRepository.saveAndFlush(payment);
            attemptRepository.saveAndFlush(attempt);
            standingCoordinator.ensureAndSyncInvoiceStatusLocked(
                    invoice, payment.getId(), PaymentStatus.REQUIRES_REVIEW, now);

            metrics.recordRequiresReview();
            auditRecorder.record(new AuditEventCommand(
                    actorUserId, actorRole, payment.getOrganizationId(),
                    "PAYMENT_REQUIRES_REVIEW", "PAYMENT", payment.getId(),
                    Map.of("code", result.responseCode(), "invoiceId", payment.getInvoiceId().toString()),
                    clientIp
            ));
        } else {
            paymentStateMachine.assertTransitionAllowed(payment.getStatus(), PaymentStatus.FAILED);
            payment.markFailed(result.responseCode(), result.sanitizedMessage(), result.providerReference(), now);
            attempt.markFailed(
                    result.providerReference(), result.responseCode(), result.sanitizedMessage(),
                    cleanMeta, durationMs, now);
            paymentRepository.saveAndFlush(payment);
            attemptRepository.saveAndFlush(attempt);

            Optional<DunningRecordEntity> existingOpen = dunningRepository.findOpenForUpdateByInvoice(
                    invoice.organizationId(), invoice.id());
            if (existingOpen.isEmpty()) {
                startDunningForFailedPayment(invoice, payment, attempt, actorUserId, actorIdentity, now);
            } else {
                DunningRecordEntity dunning = existingOpen.get();
                dunning.recordFailureMetadataWhileOpen(
                        payment.getId(), result.responseCode(), result.sanitizedMessage(), now);
                dunningRepository.saveAndFlush(dunning);
                standingCoordinator.recordDunningHistory(
                        dunning, DunningHistoryEventType.RETRY_FAILED.name(),
                        dunning.getState().name(), dunning.getState().name(), null,
                        payment.getId(), attempt.getId(), actorUserId, actorIdentity,
                        "Payment attempt failed while dunning remained open: " + result.sanitizedMessage(),
                        Map.of("failureCode", result.responseCode()), now
                );
                standingCoordinator.reconcileAccountStanding(
                        invoice.organizationId(),
                        invoice.customerId(),
                        false,
                        false,
                        AccountStatusTriggerType.PAYMENT_FAILED,
                        payment.getId(),
                        dunning.getId(),
                        result.sanitizedMessage(),
                        actorUserId,
                        actorIdentity,
                        now
                );
            }

            standingCoordinator.ensureAndSyncInvoiceStatusLocked(
                    invoice, payment.getId(), PaymentStatus.FAILED, now);

            metrics.recordFailed();
            emitPaymentFailed(payment, attempt, null, actorUserId, actorRole, clientIp, now);
        }

        List<PaymentAttemptEntity> allAttempts = attemptRepository.findByPaymentIdOrderByAttemptNumberAsc(payment.getId());
        return PaymentMapper.toPaymentResponse(payment, allAttempts);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ClaimRetryOutcome claimDunningRetryForExecution(UUID retryId, UUID actorUserId, String actorIdentity) {
        Instant now = clockProvider.now();
        Optional<PaymentRetryEntity> retryOpt = retryRepository.claimDueRetryById(retryId, now);
        if (retryOpt.isEmpty()) {
            return ClaimRetryOutcome.ofSkipped();
        }
        PaymentRetryEntity retry = retryOpt.get();

        DunningRecordEntity dunning = dunningRepository
                .findForUpdateByIdAndOrganizationId(retry.getDunningRecordId(), retry.getOrganizationId())
                .orElseThrow(() -> new PaymentException(
                        PaymentErrorCode.DUNNING_RECORD_NOT_FOUND, "Dunning record missing for scheduled retry."));

        if (!dunning.getState().isUnresolved()) {
            retry.markCancelled("Dunning record already in terminal state " + dunning.getState(), now);
            retryRepository.saveAndFlush(retry);
            return ClaimRetryOutcome.ofSkipped();
        }

        InvoiceResponse invoice = invoiceQueryApi.findInvoice(dunning.getOrganizationId(), dunning.getInvoiceId())
                .orElseThrow(() -> new PaymentException(
                        PaymentErrorCode.INVOICE_NOT_FOUND, "Invoice missing during scheduled dunning retry."));

        InvoicePaymentStatusEntity statusEntity = standingCoordinator.ensureAndSyncInvoiceStatusLocked(
                invoice, null, null, now);
        Money outstanding = Money.ofNonNegative(statusEntity.getOutstandingAmount(), invoice.currency());

        if (outstanding.isZero() || invoice.status() != InvoiceStatus.FINALIZED) {
            retry.markCancelled("Invoice already settled before scheduled Day " + retry.getRetryDayOffset() + " retry.", now);
            retryRepository.saveAndFlush(retry);
            if (outstanding.isZero()) {
                standingCoordinator.recoverDunningRecord(
                        dunning, null, DunningHistoryEventType.CREDIT_RECOVERY,
                        AccountStatusTriggerType.CREDITS_SETTLED,
                        "Settled before scheduled Day " + retry.getRetryDayOffset() + " retry",
                        actorUserId, actorIdentity, now
                );
                standingCoordinator.ensureAndSyncInvoiceStatusLocked(invoice, null, null, now);
            }
            return ClaimRetryOutcome.ofAlreadySettled();
        }

        Optional<PaymentEntity> inFlight = paymentRepository
                .findFirstByOrganizationIdAndInvoiceIdAndStatusInOrderByCreatedAtDesc(
                        invoice.organizationId(), invoice.id(), IN_FLIGHT_STATUSES);
        if (inFlight.isPresent()) {
            return ClaimRetryOutcome.ofSkipped();
        }

        dunningStateMachine.assertTransitionAllowed(dunning.getState(), DunningState.RETRYING);
        String prevDunningState = dunning.getState().name();
        dunning.markRetrying(retry.getRetryDayOffset(), now);
        dunningRepository.saveAndFlush(dunning);

        PaymentEntity payment = paymentRepository.findForUpdateByIdAndOrganizationId(
                        dunning.getPaymentId(), dunning.getOrganizationId())
                .orElse(null);

        if (payment == null || payment.getStatus() == PaymentStatus.SUCCEEDED
                || payment.getStatus() == PaymentStatus.CANCELLED) {
            payment = new PaymentEntity(
                    UuidV7Generator.next(),
                    invoice.organizationId(),
                    invoice.customerId(),
                    invoice.id(),
                    invoice.subscriptionId(),
                    invoice.currency(),
                    outstanding.amount(),
                    properties.defaultProvider(),
                    null,
                    PaymentInitiationSource.DUNNING_RETRY,
                    "DUNNING_RETRY:" + retry.getId(),
                    now
            );
        }

        paymentStateMachine.assertTransitionAllowed(payment.getStatus(), PaymentStatus.PROCESSING);
        int attemptNumber = payment.startNextAttempt(outstanding.amount(), now);
        paymentRepository.saveAndFlush(payment);

        retry.markClaimed(now);
        retryRepository.saveAndFlush(retry);

        UUID attemptId = UuidV7Generator.next();
        String providerIdemKey = "RETRY:" + retry.getId() + ":" + payment.getId() + ":" + attemptNumber;
        PaymentAttemptEntity attempt = new PaymentAttemptEntity(
                attemptId,
                payment.getId(),
                invoice.organizationId(),
                invoice.id(),
                attemptNumber,
                PaymentAttemptTriggerSource.forRetryDayOffset(retry.getRetryDayOffset()),
                retry.getId(),
                payment.getProviderName(),
                providerIdemKey,
                now
        );
        attemptRepository.saveAndFlush(attempt);

        standingCoordinator.recordDunningHistory(
                dunning,
                DunningHistoryEventType.RETRY_CLAIMED.name(),
                prevDunningState,
                DunningState.RETRYING.name(),
                retry.getRetryDayOffset(),
                payment.getId(),
                attemptId,
                actorUserId,
                actorIdentity,
                "Claimed Day " + retry.getRetryDayOffset() + " dunning retry for " + outstanding.amount().toPlainString(),
                Map.of("retryId", retry.getId().toString()),
                now
        );
        metrics.recordInitiated();

        return ClaimRetryOutcome.ofClaimed(
                retry.getId(),
                dunning.getId(),
                retry.getRetryDayOffset(),
                new ProviderChargeCommand(
                        payment.getId(),
                        attemptId,
                        invoice.organizationId(),
                        invoice.customerId(),
                        invoice.id(),
                        outstanding,
                        null,
                        providerIdemKey,
                        attemptNumber,
                        retry.getRetryDayOffset(),
                        now
                )
        );
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public RetryCompletionResult completeClaimedDunningRetry(
            ClaimRetryOutcome claim,
            ProviderChargeResult result,
            UUID actorUserId,
            String actorIdentity
    ) {
        Instant now = clockProvider.now();
        PaymentRetryEntity retry = retryRepository
                .findForUpdateByIdAndOrganizationId(claim.retryId(), claim.command().organizationId())
                .orElseThrow();
        DunningRecordEntity dunning = dunningRepository
                .findForUpdateByIdAndOrganizationId(claim.dunningRecordId(), claim.command().organizationId())
                .orElseThrow();
        PaymentEntity payment = paymentRepository
                .findForUpdateByIdAndOrganizationId(claim.command().paymentId(), claim.command().organizationId())
                .orElseThrow();
        PaymentAttemptEntity attempt = attemptRepository.findById(claim.command().attemptId()).orElseThrow();
        InvoiceResponse invoice = invoiceQueryApi
                .findInvoice(claim.command().organizationId(), claim.command().invoiceId())
                .orElseThrow();

        Map<String, Object> cleanMeta = TokenSanitizer.sanitizeMetadata(result.sanitizedMetadata());
        int durationMs = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, result.durationMs()));
        metrics.recordDunningRetryExecuted();

        if (result.outcome().isSucceeded()) {
            paymentStateMachine.assertTransitionAllowed(payment.getStatus(), PaymentStatus.SUCCEEDED);
            payment.markSucceeded(result.providerReference(), now);
            attempt.markSucceeded(result.providerReference(), cleanMeta, durationMs, now);
            retry.markExecuted(attempt.getId(), null, null, now);
            paymentRepository.saveAndFlush(payment);
            attemptRepository.saveAndFlush(attempt);
            retryRepository.saveAndFlush(retry);

            InvoicePaymentStatusEntity statusEntity = standingCoordinator.ensureAndSyncInvoiceStatusLocked(
                    invoice, payment.getId(), PaymentStatus.SUCCEEDED, now);

            standingCoordinator.recordDunningHistory(
                    dunning, DunningHistoryEventType.RETRY_SUCCEEDED.name(),
                    dunning.getState().name(), DunningState.RETRYING.name(), claim.retryDayOffset(),
                    payment.getId(), attempt.getId(), actorUserId, actorIdentity,
                    "Day " + claim.retryDayOffset() + " retry succeeded.", Map.of(), now
            );

            if (statusEntity.getOutstandingAmount().compareTo(BigDecimal.ZERO) == 0) {
                standingCoordinator.recoverDunningRecord(
                        dunning, payment.getId(), DunningHistoryEventType.RETRY_SUCCEEDED,
                        AccountStatusTriggerType.PAYMENT_SUCCEEDED,
                        "Recovered via Day " + claim.retryDayOffset() + " automatic dunning retry",
                        actorUserId, actorIdentity, now
                );
                standingCoordinator.ensureAndSyncInvoiceStatusLocked(
                        invoice, payment.getId(), PaymentStatus.SUCCEEDED, now);
            }

            metrics.recordSucceeded();
            emitPaymentSucceeded(payment, attempt, statusEntity.getOutstandingAmount(), actorUserId, "SYSTEM", null, now);
            publishRetryExecutedEvent(dunning, retry, attempt, true, result.responseCode(), payment.getAmount(), now);
            return RetryCompletionResult.RECOVERED;
        }

        if (result.outcome().isUncertain()) {
            paymentStateMachine.assertTransitionAllowed(payment.getStatus(), PaymentStatus.REQUIRES_REVIEW);
            payment.markRequiresReview(result.responseCode(), result.sanitizedMessage(), result.providerReference(), now);
            attempt.markRequiresReview(
                    result.providerReference(), result.responseCode(), result.sanitizedMessage(),
                    cleanMeta, durationMs, now);
            retry.markExecuted(attempt.getId(), result.responseCode(), result.sanitizedMessage(), now);
            paymentRepository.saveAndFlush(payment);
            attemptRepository.saveAndFlush(attempt);
            retryRepository.saveAndFlush(retry);

            standingCoordinator.ensureAndSyncInvoiceStatusLocked(
                    invoice, payment.getId(), PaymentStatus.REQUIRES_REVIEW, now);
            standingCoordinator.recordDunningHistory(
                    dunning, DunningHistoryEventType.RETRY_UNCERTAIN.name(),
                    DunningState.RETRYING.name(), DunningState.RETRYING.name(), claim.retryDayOffset(),
                    payment.getId(), attempt.getId(), actorUserId, actorIdentity,
                    "Day " + claim.retryDayOffset() + " retry returned uncertain timeout requiring review.",
                    Map.of("code", result.responseCode()), now
            );
            metrics.recordRequiresReview();
            publishRetryExecutedEvent(dunning, retry, attempt, false, result.responseCode(), payment.getAmount(), now);
            return RetryCompletionResult.FAILED_CONTINUE;
        }

        // Deterministic failure
        paymentStateMachine.assertTransitionAllowed(payment.getStatus(), PaymentStatus.FAILED);
        payment.markFailed(result.responseCode(), result.sanitizedMessage(), result.providerReference(), now);
        attempt.markFailed(
                result.providerReference(), result.responseCode(), result.sanitizedMessage(),
                cleanMeta, durationMs, now);
        retry.markExecuted(attempt.getId(), result.responseCode(), result.sanitizedMessage(), now);
        paymentRepository.saveAndFlush(payment);
        attemptRepository.saveAndFlush(attempt);
        retryRepository.saveAndFlush(retry);

        metrics.recordFailed();
        emitPaymentFailed(payment, attempt, claim.retryDayOffset(), actorUserId, "SYSTEM", null, now);
        publishRetryExecutedEvent(dunning, retry, attempt, false, result.responseCode(), payment.getAmount(), now);

        List<PaymentRetryEntity> remainingScheduled = retryRepository
                .findByDunningRecordIdAndStatusOrderByRetryDayOffsetAsc(
                        dunning.getId(), PaymentRetryStatus.SCHEDULED);

        if (remainingScheduled.isEmpty()) {
            // Day 7 exhausted (final retry failed) -> suspend account & subscription
            dunningStateMachine.assertTransitionAllowed(dunning.getState(), DunningState.SUSPENDED);
            DunningState prev = dunning.getState();
            dunning.markSuspended(result.responseCode(), result.sanitizedMessage(), now);
            dunningRepository.saveAndFlush(dunning);

            standingCoordinator.recordDunningHistory(
                    dunning, DunningHistoryEventType.ESCALATED_TO_SUSPENDED.name(),
                    prev.name(), DunningState.SUSPENDED.name(), claim.retryDayOffset(),
                    payment.getId(), attempt.getId(), actorUserId, actorIdentity,
                    "Day " + claim.retryDayOffset() + " final dunning retry failed; suspending account.",
                    Map.of("failureCode", result.responseCode()), now
            );

            standingCoordinator.ensureAndSyncInvoiceStatusLocked(invoice, payment.getId(), PaymentStatus.FAILED, now);

            standingCoordinator.reconcileAccountStanding(
                    dunning.getOrganizationId(),
                    dunning.getCustomerId(),
                    false,
                    false,
                    AccountStatusTriggerType.DUNNING_EXHAUSTED,
                    payment.getId(),
                    dunning.getId(),
                    "Dunning retry policy exhausted after Day " + claim.retryDayOffset() + ": " + result.sanitizedMessage(),
                    actorUserId,
                    actorIdentity,
                    now
            );

            subscriptionDunningApi.suspendCustomerSubscriptionsForNonPayment(
                    dunning.getOrganizationId(),
                    dunning.getCustomerId(),
                    actorUserId,
                    actorIdentity != null ? actorIdentity : "SYSTEM_DUNNING",
                    "Account suspended after Day " + claim.retryDayOffset() + " dunning failure for invoice " + invoice.invoiceNumber()
            );

            metrics.recordDunningSuspended();

            eventPublisher.publishEvent(new DunningEscalatedEvent(
                    UuidV7Generator.next(),
                    dunning.getId(),
                    dunning.getOrganizationId(),
                    dunning.getCustomerId(),
                    dunning.getInvoiceId(),
                    dunning.getSubscriptionId(),
                    payment.getId(),
                    prev,
                    DunningState.SUSPENDED,
                    claim.retryDayOffset(),
                    claim.command().amount().amount(),
                    dunning.getCurrency(),
                    result.sanitizedMessage(),
                    now
            ));
            outboxWriter.enqueue(new OutboxCommand(
                    "DUNNING",
                    dunning.getId(),
                    "dunning.suspended",
                    Map.of(
                            "dunningRecordId", dunning.getId().toString(),
                            "organizationId", dunning.getOrganizationId().toString(),
                            "customerId", dunning.getCustomerId().toString(),
                            "invoiceId", dunning.getInvoiceId().toString(),
                            "retryDayOffset", claim.retryDayOffset(),
                            "failureCode", result.responseCode()
                    )
            ));
            return RetryCompletionResult.SUSPENDED;
        }

        Instant nextScheduledAt = remainingScheduled.get(0).getScheduledAt();
        dunningStateMachine.assertTransitionAllowed(dunning.getState(), DunningState.PAST_DUE);
        DunningState prev = dunning.getState();
        dunning.recordRetryFailedAwaitingNext(nextScheduledAt, result.responseCode(), result.sanitizedMessage(), now);
        dunningRepository.saveAndFlush(dunning);

        standingCoordinator.recordDunningHistory(
                dunning, DunningHistoryEventType.RETRY_FAILED.name(),
                prev.name(), DunningState.PAST_DUE.name(), claim.retryDayOffset(),
                payment.getId(), attempt.getId(), actorUserId, actorIdentity,
                "Day " + claim.retryDayOffset() + " retry failed; next retry scheduled at " + nextScheduledAt,
                Map.of("failureCode", result.responseCode(), "nextRetryAt", nextScheduledAt.toString()),
                now
        );
        standingCoordinator.ensureAndSyncInvoiceStatusLocked(invoice, payment.getId(), PaymentStatus.FAILED, now);
        return RetryCompletionResult.FAILED_CONTINUE;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markUnexpectedExceptionRequiresReview(UUID organizationId, UUID paymentId, UUID attemptId, String detail) {
        Instant now = clockProvider.now();
        paymentRepository.findForUpdateByIdAndOrganizationId(paymentId, organizationId).ifPresent(p -> {
            if (p.getStatus() == PaymentStatus.PROCESSING) {
                p.markRequiresReview("INTERNAL_COMPLETION_ERROR", detail, p.getProviderPaymentRef(), now);
                paymentRepository.saveAndFlush(p);
            }
        });
        attemptRepository.findById(attemptId).ifPresent(a -> {
            if (a.getStatus() == PaymentAttemptStatus.INITIATED) {
                a.markRequiresReview(a.getProviderReference(), "INTERNAL_COMPLETION_ERROR", detail, Map.of(), 0, now);
                attemptRepository.saveAndFlush(a);
            }
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PaymentResponse resolveRequiresReviewPayment(
            UUID organizationId,
            UUID paymentId,
            boolean approveSuccess,
            String providerReference,
            String reason,
            UUID actorUserId,
            String actorRole,
            String actorIdentity,
            String clientIp
    ) {
        Instant now = clockProvider.now();
        PaymentEntity payment = paymentRepository.findForUpdateByIdAndOrganizationId(paymentId, organizationId)
                .orElseThrow(() -> new PaymentException(
                        PaymentErrorCode.PAYMENT_NOT_FOUND, "Payment " + paymentId + " was not found."));
        if (payment.getStatus() != PaymentStatus.REQUIRES_REVIEW) {
            throw new PaymentException(
                    PaymentErrorCode.INVALID_STATE_TRANSITION,
                    "Only REQUIRES_REVIEW payments can be resolved (current status: " + payment.getStatus() + ")."
            );
        }

        InvoiceResponse invoice = invoiceQueryApi.findInvoice(organizationId, payment.getInvoiceId())
                .orElseThrow(() -> new PaymentException(
                        PaymentErrorCode.INVOICE_NOT_FOUND, "Invoice missing for review resolution."));

        List<PaymentAttemptEntity> attempts = attemptRepository.findByPaymentIdOrderByAttemptNumberAsc(paymentId);
        PaymentAttemptEntity latestAttempt = attempts.isEmpty() ? null : attempts.get(attempts.size() - 1);
        String resolvedRef = (providerReference != null && !providerReference.isBlank())
                ? providerReference.trim()
                : payment.getProviderPaymentRef();

        if (approveSuccess) {
            paymentStateMachine.assertTransitionAllowed(PaymentStatus.REQUIRES_REVIEW, PaymentStatus.SUCCEEDED);
            payment.markSucceeded(resolvedRef, now);
            paymentRepository.saveAndFlush(payment);

            int nextAttemptNum = (latestAttempt != null ? latestAttempt.getAttemptNumber() : 0) + 1;
            PaymentAttemptEntity resolutionAttempt = new PaymentAttemptEntity(
                    UuidV7Generator.next(), payment.getId(), organizationId, payment.getInvoiceId(),
                    nextAttemptNum, PaymentAttemptTriggerSource.MANUAL_REVIEW_RESOLUTION,
                    null, payment.getProviderName(), "REVIEW_APPROVE:" + payment.getId(), now
            );
            resolutionAttempt.markSucceeded(resolvedRef, Map.of("resolvedBy", actorIdentity, "reason", reason), 0, now);
            attemptRepository.saveAndFlush(resolutionAttempt);

            InvoicePaymentStatusEntity statusEntity = standingCoordinator.ensureAndSyncInvoiceStatusLocked(
                    invoice, payment.getId(), PaymentStatus.SUCCEEDED, now);

            Optional<DunningRecordEntity> openDunning = dunningRepository.findOpenForUpdateByInvoice(
                    organizationId, invoice.id());
            if (openDunning.isPresent() && statusEntity.getOutstandingAmount().compareTo(BigDecimal.ZERO) == 0) {
                standingCoordinator.recoverDunningRecord(
                        openDunning.get(), payment.getId(), DunningHistoryEventType.MANUAL_RECOVERY,
                        AccountStatusTriggerType.PAYMENT_SUCCEEDED,
                        "Resolved uncertain payment as succeeded: " + reason,
                        actorUserId, actorIdentity, now
                );
                standingCoordinator.ensureAndSyncInvoiceStatusLocked(invoice, payment.getId(), PaymentStatus.SUCCEEDED, now);
            }
            metrics.recordSucceeded();
            emitPaymentSucceeded(payment, resolutionAttempt, statusEntity.getOutstandingAmount(), actorUserId, actorRole, clientIp, now);
        } else {
            paymentStateMachine.assertTransitionAllowed(PaymentStatus.REQUIRES_REVIEW, PaymentStatus.FAILED);
            payment.markFailed("REVIEW_DECLINED", reason, resolvedRef, now);
            paymentRepository.saveAndFlush(payment);

            int nextAttemptNum = (latestAttempt != null ? latestAttempt.getAttemptNumber() : 0) + 1;
            PaymentAttemptEntity resolutionAttempt = new PaymentAttemptEntity(
                    UuidV7Generator.next(), payment.getId(), organizationId, payment.getInvoiceId(),
                    nextAttemptNum, PaymentAttemptTriggerSource.MANUAL_REVIEW_RESOLUTION,
                    null, payment.getProviderName(), "REVIEW_DECLINE:" + payment.getId(), now
            );
            resolutionAttempt.markFailed(resolvedRef, "REVIEW_DECLINED", reason, Map.of("resolvedBy", actorIdentity), 0, now);
            attemptRepository.saveAndFlush(resolutionAttempt);

            Optional<DunningRecordEntity> openDunning = dunningRepository.findOpenForUpdateByInvoice(
                    organizationId, invoice.id());
            if (openDunning.isEmpty()) {
                startDunningForFailedPayment(invoice, payment, resolutionAttempt, actorUserId, actorIdentity, now);
            } else {
                DunningRecordEntity dunning = openDunning.get();
                List<PaymentRetryEntity> remainingScheduled = retryRepository
                        .findByDunningRecordIdAndStatusOrderByRetryDayOffsetAsc(
                                dunning.getId(), PaymentRetryStatus.SCHEDULED);
                if (remainingScheduled.isEmpty()) {
                    DunningState prev = dunning.getState();
                    dunningStateMachine.assertTransitionAllowed(prev, DunningState.SUSPENDED);
                    dunning.markSuspended("REVIEW_DECLINED", reason, now);
                    dunningRepository.saveAndFlush(dunning);
                    standingCoordinator.reconcileAccountStanding(
                            organizationId, invoice.customerId(), false, false,
                            AccountStatusTriggerType.DUNNING_EXHAUSTED, payment.getId(), dunning.getId(),
                            reason, actorUserId, actorIdentity, now
                    );
                    subscriptionDunningApi.suspendCustomerSubscriptionsForNonPayment(
                            organizationId, invoice.customerId(), actorUserId, actorIdentity, reason);
                    metrics.recordDunningSuspended();
                } else {
                    dunning.recordRetryFailedAwaitingNext(
                            remainingScheduled.get(0).getScheduledAt(), "REVIEW_DECLINED", reason, now);
                    dunningRepository.saveAndFlush(dunning);
                }
            }
            standingCoordinator.ensureAndSyncInvoiceStatusLocked(invoice, payment.getId(), PaymentStatus.FAILED, now);
            metrics.recordFailed();
            emitPaymentFailed(payment, resolutionAttempt, null, actorUserId, actorRole, clientIp, now);
        }

        auditRecorder.record(new AuditEventCommand(
                actorUserId, actorRole, organizationId,
                "PAYMENT_REVIEW_RESOLVED", "PAYMENT", payment.getId(),
                Map.of("approved", approveSuccess, "reason", reason),
                clientIp
        ));

        return PaymentMapper.toPaymentResponse(
                payment, attemptRepository.findByPaymentIdOrderByAttemptNumberAsc(payment.getId()));
    }

    private void startDunningForFailedPayment(
            InvoiceResponse invoice,
            PaymentEntity payment,
            PaymentAttemptEntity attempt,
            UUID actorUserId,
            String actorIdentity,
            Instant failedAt
    ) {
        List<DunningSchedulePolicy.ScheduledRetrySpec> schedule = dunningSchedulePolicy.buildSchedule(
                failedAt,
                properties.dunning() != null ? properties.dunning().retryOffsetDays() : DunningSchedulePolicy.DEFAULT_RETRY_OFFSET_DAYS
        );
        Instant firstRetryAt = schedule.get(0).scheduledAt();

        UUID dunningId = UuidV7Generator.next();
        DunningRecordEntity dunning = new DunningRecordEntity(
                dunningId,
                invoice.organizationId(),
                invoice.customerId(),
                invoice.id(),
                invoice.subscriptionId(),
                payment.getId(),
                invoice.currency(),
                payment.getAmount(),
                failedAt,
                firstRetryAt,
                attempt.getFailureCode(),
                attempt.getFailureDescription(),
                failedAt
        );
        dunningRepository.saveAndFlush(dunning);

        List<Instant> scheduledInstants = new ArrayList<>();
        for (DunningSchedulePolicy.ScheduledRetrySpec spec : schedule) {
            PaymentRetryEntity retry = new PaymentRetryEntity(
                    UuidV7Generator.next(),
                    invoice.organizationId(),
                    dunningId,
                    payment.getId(),
                    invoice.id(),
                    spec.retryDayOffset(),
                    spec.scheduledAt(),
                    failedAt
            );
            retryRepository.saveAndFlush(retry);
            scheduledInstants.add(spec.scheduledAt());
            standingCoordinator.recordDunningHistory(
                    dunning,
                    DunningHistoryEventType.RETRY_SCHEDULED.name(),
                    DunningState.PAST_DUE.name(),
                    DunningState.PAST_DUE.name(),
                    spec.retryDayOffset(),
                    payment.getId(),
                    attempt.getId(),
                    actorUserId,
                    actorIdentity,
                    "Scheduled Day " + spec.retryDayOffset() + " retry at " + spec.scheduledAt(),
                    Map.of("retryId", retry.getId().toString(), "scheduledAt", spec.scheduledAt().toString()),
                    failedAt
            );
        }

        standingCoordinator.recordDunningHistory(
                dunning,
                DunningHistoryEventType.DUNNING_STARTED.name(),
                null,
                DunningState.PAST_DUE.name(),
                0,
                payment.getId(),
                attempt.getId(),
                actorUserId,
                actorIdentity,
                "Initial payment failed: " + attempt.getFailureDescription(),
                Map.of("failureCode", attempt.getFailureCode()),
                failedAt
        );

        standingCoordinator.reconcileAccountStanding(
                invoice.organizationId(),
                invoice.customerId(),
                false,
                false,
                AccountStatusTriggerType.PAYMENT_FAILED,
                payment.getId(),
                dunningId,
                "Payment failed for invoice " + invoice.invoiceNumber() + ": " + attempt.getFailureDescription(),
                actorUserId,
                actorIdentity,
                failedAt
        );

        if (invoice.subscriptionId() != null) {
            subscriptionDunningApi.markPastDue(
                    invoice.organizationId(),
                    invoice.subscriptionId(),
                    actorUserId,
                    actorIdentity != null ? actorIdentity : "SYSTEM_DUNNING",
                    "Payment failure started dunning for invoice " + invoice.invoiceNumber()
            );
        }

        metrics.recordDunningStarted();

        eventPublisher.publishEvent(new DunningRetryScheduledEvent(
                UuidV7Generator.next(),
                dunningId,
                invoice.organizationId(),
                invoice.customerId(),
                invoice.id(),
                invoice.subscriptionId(),
                payment.getId(),
                payment.getAmount(),
                invoice.currency(),
                scheduledInstants,
                firstRetryAt,
                failedAt
        ));
        eventPublisher.publishEvent(new DunningEscalatedEvent(
                UuidV7Generator.next(),
                dunningId,
                invoice.organizationId(),
                invoice.customerId(),
                invoice.id(),
                invoice.subscriptionId(),
                payment.getId(),
                null,
                DunningState.PAST_DUE,
                0,
                payment.getAmount(),
                invoice.currency(),
                attempt.getFailureDescription(),
                failedAt
        ));
        outboxWriter.enqueue(new OutboxCommand(
                "DUNNING",
                dunningId,
                "dunning.started",
                Map.of(
                        "dunningRecordId", dunningId.toString(),
                        "organizationId", invoice.organizationId().toString(),
                        "customerId", invoice.customerId().toString(),
                        "invoiceId", invoice.id().toString(),
                        "nextRetryAt", firstRetryAt.toString(),
                        "state", DunningState.PAST_DUE.name()
                )
        ));
    }

    private void emitPaymentSucceeded(
            PaymentEntity payment,
            PaymentAttemptEntity attempt,
            BigDecimal remainingBalance,
            UUID actorUserId,
            String actorRole,
            String clientIp,
            Instant now
    ) {
        UUID eventId = UuidV7Generator.next();
        eventPublisher.publishEvent(new PaymentSucceededEvent(
                eventId,
                payment.getId(),
                attempt.getId(),
                payment.getOrganizationId(),
                payment.getCustomerId(),
                payment.getInvoiceId(),
                payment.getSubscriptionId(),
                payment.getAmount(),
                remainingBalance,
                payment.getCurrency(),
                attempt.getProviderReference(),
                now
        ));
        Map<String, Object> outboxPayload = new LinkedHashMap<>();
        outboxPayload.put("eventId", eventId.toString());
        outboxPayload.put("paymentId", payment.getId().toString());
        outboxPayload.put("organizationId", payment.getOrganizationId().toString());
        outboxPayload.put("customerId", payment.getCustomerId().toString());
        outboxPayload.put("invoiceId", payment.getInvoiceId().toString());
        outboxPayload.put("amount", payment.getAmount());
        outboxPayload.put("currency", payment.getCurrency().name());
        if (attempt.getProviderReference() != null) {
            outboxPayload.put("providerReference", attempt.getProviderReference());
        }
        outboxWriter.enqueue(new OutboxCommand("PAYMENT", payment.getId(), "payment.succeeded", outboxPayload));
        auditRecorder.record(new AuditEventCommand(
                actorUserId, actorRole, payment.getOrganizationId(),
                "PAYMENT_SUCCEEDED", "PAYMENT", payment.getId(),
                Map.of("invoiceId", payment.getInvoiceId().toString(), "amount", payment.getAmount().toPlainString()),
                clientIp
        ));
    }

    private void emitPaymentFailed(
            PaymentEntity payment,
            PaymentAttemptEntity attempt,
            Integer retryDayOffset,
            UUID actorUserId,
            String actorRole,
            String clientIp,
            Instant now
    ) {
        UUID eventId = UuidV7Generator.next();
        eventPublisher.publishEvent(new PaymentFailedEvent(
                eventId,
                payment.getId(),
                attempt.getId(),
                payment.getOrganizationId(),
                payment.getCustomerId(),
                payment.getInvoiceId(),
                payment.getSubscriptionId(),
                payment.getAmount(),
                payment.getCurrency(),
                attempt.getAttemptNumber(),
                retryDayOffset,
                attempt.getFailureCode(),
                attempt.getFailureDescription(),
                now
        ));
        Map<String, Object> outboxPayload = new LinkedHashMap<>();
        outboxPayload.put("eventId", eventId.toString());
        outboxPayload.put("paymentId", payment.getId().toString());
        outboxPayload.put("organizationId", payment.getOrganizationId().toString());
        outboxPayload.put("customerId", payment.getCustomerId().toString());
        outboxPayload.put("invoiceId", payment.getInvoiceId().toString());
        outboxPayload.put("amount", payment.getAmount());
        outboxPayload.put("currency", payment.getCurrency().name());
        outboxPayload.put("attemptNumber", attempt.getAttemptNumber());
        outboxPayload.put("failureCode", attempt.getFailureCode() != null ? attempt.getFailureCode() : "FAILED");
        outboxWriter.enqueue(new OutboxCommand("PAYMENT", payment.getId(), "payment.failed", outboxPayload));
        auditRecorder.record(new AuditEventCommand(
                actorUserId, actorRole, payment.getOrganizationId(),
                "PAYMENT_FAILED", "PAYMENT", payment.getId(),
                Map.of("invoiceId", payment.getInvoiceId().toString(),
                        "failureCode", attempt.getFailureCode() != null ? attempt.getFailureCode() : "FAILED"),
                clientIp
        ));
    }

    private void publishRetryExecutedEvent(
            DunningRecordEntity dunning,
            PaymentRetryEntity retry,
            PaymentAttemptEntity attempt,
            boolean succeeded,
            String outcomeCode,
            BigDecimal amount,
            Instant now
    ) {
        eventPublisher.publishEvent(new DunningRetryExecutedEvent(
                UuidV7Generator.next(),
                dunning.getId(),
                retry.getId(),
                attempt.getId(),
                dunning.getOrganizationId(),
                dunning.getCustomerId(),
                dunning.getInvoiceId(),
                dunning.getSubscriptionId(),
                attempt.getPaymentId(),
                retry.getRetryDayOffset(),
                succeeded,
                outcomeCode,
                amount,
                dunning.getCurrency(),
                now
        ));
    }

    private void verifyIdempotencyFingerprint(
            PaymentEntity existing,
            UUID requestedInvoiceId,
            InitiatePaymentRequest request,
            String requestedMaskedToken,
            String key
    ) {
        if (!existing.getInvoiceId().equals(requestedInvoiceId)) {
            throw new PaymentException(
                    PaymentErrorCode.IDEMPOTENCY_CONFLICT,
                    "Idempotency-Key '" + key + "' was already used for a different invoice."
            );
        }
        if (request != null && request.currency() != null && existing.getCurrency() != request.currency()) {
            throw new PaymentException(
                    PaymentErrorCode.IDEMPOTENCY_CONFLICT,
                    "Idempotency-Key '" + key + "' was already used with currency " + existing.getCurrency() + "."
            );
        }
        if (request != null && request.amount() != null) {
            BigDecimal normalized = Money.ofNonNegative(request.amount(), existing.getCurrency()).amount();
            if (existing.getAmount().compareTo(normalized) != 0) {
                throw new PaymentException(
                        PaymentErrorCode.IDEMPOTENCY_CONFLICT,
                        "Idempotency-Key '" + key + "' was already used with amount " + existing.getAmount() + "."
                );
            }
        }
        if (!Objects.equals(existing.getPaymentMethodTokenMasked(), requestedMaskedToken)) {
            throw new PaymentException(
                    PaymentErrorCode.IDEMPOTENCY_CONFLICT,
                    "Idempotency-Key '" + key + "' was already used with a different payment method token."
            );
        }
    }

    private static String sanitizeKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return null;
        }
        String trimmed = rawKey.trim();
        if (trimmed.length() > 128) {
            throw new IllegalArgumentException("Idempotency-Key must not exceed 128 characters.");
        }
        return trimmed;
    }

    public record PreparePaymentOutcome(
            boolean ready,
            boolean replayed,
            boolean nothingDue,
            ProviderChargeCommand command,
            PaymentResponse replayedResponse
    ) {
        public static PreparePaymentOutcome ofReady(ProviderChargeCommand cmd) {
            return new PreparePaymentOutcome(true, false, false, cmd, null);
        }

        public static PreparePaymentOutcome ofReplayed(PaymentResponse response) {
            return new PreparePaymentOutcome(false, true, false, null, response);
        }

        public static PreparePaymentOutcome ofNothingDue() {
            return new PreparePaymentOutcome(false, false, true, null, null);
        }
    }

    public record ClaimRetryOutcome(
            boolean claimed,
            boolean alreadySettled,
            UUID retryId,
            UUID dunningRecordId,
            int retryDayOffset,
            ProviderChargeCommand command
    ) {
        public static ClaimRetryOutcome ofClaimed(UUID retryId, UUID dunningId, int dayOffset, ProviderChargeCommand cmd) {
            return new ClaimRetryOutcome(true, false, retryId, dunningId, dayOffset, cmd);
        }

        public static ClaimRetryOutcome ofAlreadySettled() {
            return new ClaimRetryOutcome(false, true, null, null, 0, null);
        }

        public static ClaimRetryOutcome ofSkipped() {
            return new ClaimRetryOutcome(false, false, null, null, 0, null);
        }
    }

    public enum RetryCompletionResult {
        RECOVERED,
        FAILED_CONTINUE,
        SUSPENDED
    }
}
