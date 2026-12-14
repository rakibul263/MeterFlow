package com.meterflow.payments.application;

import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.invoicing.api.InvoiceFinalizedEvent;
import com.meterflow.invoicing.api.InvoiceQueryApi;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.payments.api.CustomerPaymentAccountResponse;
import com.meterflow.payments.api.DunningRecordResponse;
import com.meterflow.payments.api.InitiatePaymentRequest;
import com.meterflow.payments.api.InvoicePaymentOverviewResponse;
import com.meterflow.payments.api.InvoicePaymentSummaryResponse;
import com.meterflow.payments.api.PaymentAttemptTriggerSource;
import com.meterflow.payments.api.PaymentInitiationSource;
import com.meterflow.payments.api.PaymentProvider;
import com.meterflow.payments.api.PaymentProviderOutcome;
import com.meterflow.payments.api.PaymentQueryApi;
import com.meterflow.payments.api.PaymentResponse;
import com.meterflow.payments.api.PaymentStatus;
import com.meterflow.payments.api.ProviderChargeResult;
import com.meterflow.payments.api.ResolveReviewPaymentRequest;
import com.meterflow.payments.domain.PaymentErrorCode;
import com.meterflow.payments.domain.PaymentException;
import com.meterflow.payments.infrastructure.persistence.CustomerPaymentAccountEntity;
import com.meterflow.payments.infrastructure.persistence.CustomerPaymentAccountJpaRepository;
import com.meterflow.payments.infrastructure.persistence.CustomerPaymentStatusHistoryJpaRepository;
import com.meterflow.payments.infrastructure.persistence.DunningHistoryJpaRepository;
import com.meterflow.payments.infrastructure.persistence.DunningRecordEntity;
import com.meterflow.payments.infrastructure.persistence.DunningRecordJpaRepository;
import com.meterflow.payments.infrastructure.persistence.InvoicePaymentStatusEntity;
import com.meterflow.payments.infrastructure.persistence.PaymentAttemptJpaRepository;
import com.meterflow.payments.infrastructure.persistence.PaymentEntity;
import com.meterflow.payments.infrastructure.persistence.PaymentJpaRepository;
import com.meterflow.payments.infrastructure.persistence.PaymentRetryJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.PagedResponse;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Orchestrates tenant-safe payment initiation, external/mock gateway execution WITHOUT open
 * database transactions, manual review resolution, and PaymentQueryApi read facades.
 */
@Service
public class PaymentExecutionService implements PaymentQueryApi {

    private static final Logger log = LoggerFactory.getLogger(PaymentExecutionService.class);

    private final PaymentOrganizationContextResolver contextResolver;
    private final PaymentTransactionHelper txHelper;
    private final CustomerAccountStandingCoordinator standingCoordinator;
    private final PaymentProvider paymentProvider;
    private final InvoiceQueryApi invoiceQueryApi;
    private final PaymentJpaRepository paymentRepository;
    private final PaymentAttemptJpaRepository attemptRepository;
    private final DunningRecordJpaRepository dunningRepository;
    private final PaymentRetryJpaRepository retryRepository;
    private final DunningHistoryJpaRepository dunningHistoryRepository;
    private final CustomerPaymentAccountJpaRepository accountRepository;
    private final CustomerPaymentStatusHistoryJpaRepository accountHistoryRepository;
    private final MeterFlowPaymentProperties properties;
    private final PaymentMetrics metrics;
    private final ClockProvider clockProvider;

    public PaymentExecutionService(
            PaymentOrganizationContextResolver contextResolver,
            PaymentTransactionHelper txHelper,
            CustomerAccountStandingCoordinator standingCoordinator,
            PaymentProvider paymentProvider,
            InvoiceQueryApi invoiceQueryApi,
            PaymentJpaRepository paymentRepository,
            PaymentAttemptJpaRepository attemptRepository,
            DunningRecordJpaRepository dunningRepository,
            PaymentRetryJpaRepository retryRepository,
            DunningHistoryJpaRepository dunningHistoryRepository,
            CustomerPaymentAccountJpaRepository accountRepository,
            CustomerPaymentStatusHistoryJpaRepository accountHistoryRepository,
            MeterFlowPaymentProperties properties,
            PaymentMetrics metrics,
            ClockProvider clockProvider
    ) {
        this.contextResolver = contextResolver;
        this.txHelper = txHelper;
        this.standingCoordinator = standingCoordinator;
        this.paymentProvider = paymentProvider;
        this.invoiceQueryApi = invoiceQueryApi;
        this.paymentRepository = paymentRepository;
        this.attemptRepository = attemptRepository;
        this.dunningRepository = dunningRepository;
        this.retryRepository = retryRepository;
        this.dunningHistoryRepository = dunningHistoryRepository;
        this.accountRepository = accountRepository;
        this.accountHistoryRepository = accountHistoryRepository;
        this.properties = properties;
        this.metrics = metrics;
        this.clockProvider = clockProvider;
    }

    /**
     * Initiates payment against a FINALIZED invoice without holding DB locks across provider invocation.
     */
    public InitiationResult initiateInvoicePayment(
            String orgHeader,
            UUID invoiceId,
            String idempotencyKey,
            InitiatePaymentRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        Timer.Sample sample = metrics.startSample();
        try {
            var prep = txHelper.prepareNewPaymentAttempt(
                    tenant.organizationId(),
                    invoiceId,
                    request,
                    PaymentInitiationSource.MANUAL_PORTAL,
                    PaymentAttemptTriggerSource.MANUAL,
                    paymentProvider.providerName(),
                    idempotencyKey,
                    tenant.actorUserId(),
                    tenant.actorRole(),
                    tenant.actorEmail(),
                    clientIp
            );

            if (prep.replayed()) {
                return new InitiationResult(prep.replayedResponse(), true);
            }
            if (!prep.ready() || prep.command() == null) {
                throw new PaymentException(
                        PaymentErrorCode.INVOICE_ALREADY_SETTLED,
                        "Invoice has no remaining payable balance."
                );
            }

            ProviderChargeResult result = invokeProviderSafely(prep.command());
            try {
                PaymentResponse response = txHelper.completePreparedAttempt(
                        prep.command(), result, tenant.actorUserId(), tenant.actorRole(), tenant.actorEmail(), clientIp);
                return new InitiationResult(response, false);
            } catch (RuntimeException ex) {
                log.error("Failed persisting payment {} result after provider call; flagging REQUIRES_REVIEW",
                        prep.command().paymentId(), ex);
                txHelper.markUnexpectedExceptionRequiresReview(
                        tenant.organizationId(), prep.command().paymentId(), prep.command().attemptId(),
                        ex.getMessage());
                throw ex;
            }
        } finally {
            metrics.stopExecutionTimer(sample);
        }
    }

    /**
     * Automatically collects a newly finalized invoice when configured and payable > 0.
     *
     * <p>Runs with {@link Propagation#NOT_SUPPORTED} because this method is invoked from a
     * transactional {@code @ApplicationModuleListener}. Suspending that outer transaction
     * releases the invoice payment-status lock before {@link PaymentTransactionHelper}
     * opens its own {@code REQUIRES_NEW} attempt transaction; otherwise the two
     * transactions deadlock on the same invoice row.</p>
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void handleFinalizedInvoiceCollection(InvoiceFinalizedEvent event) {
        Optional<InvoicePaymentSummaryResponse> initial = standingCoordinator.syncInvoiceByCreditChange(
                event.organizationId(), event.invoiceId(), "Invoice finalized");
        if (!properties.autoCollectOnFinalization() || initial.isEmpty()) {
            return;
        }
        if (initial.get().outstandingAmount().signum() <= 0) {
            return;
        }
        if (!paymentRepository.findByOrganizationIdAndInvoiceIdOrderByCreatedAtDescIdDesc(
                event.organizationId(), event.invoiceId()).isEmpty()) {
            return;
        }

        Timer.Sample sample = metrics.startSample();
        try {
            var prep = txHelper.prepareNewPaymentAttempt(
                    event.organizationId(),
                    event.invoiceId(),
                    new InitiatePaymentRequest(null, event.currency(), null, "Automatic collection upon finalization"),
                    PaymentInitiationSource.AUTO_FINALIZATION,
                    PaymentAttemptTriggerSource.INITIAL,
                    paymentProvider.providerName(),
                    "AUTO_FIN:" + event.invoiceId(),
                    null,
                    "SYSTEM",
                    "SYSTEM_BILLING",
                    null
            );
            if (!prep.ready() || prep.replayed() || prep.nothingDue()) {
                return;
            }
            ProviderChargeResult result = invokeProviderSafely(prep.command());
            try {
                txHelper.completePreparedAttempt(
                        prep.command(), result, null, "SYSTEM", "SYSTEM_BILLING", null);
            } catch (RuntimeException ex) {
                log.error("Failed persisting automatic collection outcome for invoice {}", event.invoiceId(), ex);
                txHelper.markUnexpectedExceptionRequiresReview(
                        event.organizationId(), prep.command().paymentId(), prep.command().attemptId(),
                        ex.getMessage());
            }
        } finally {
            metrics.stopExecutionTimer(sample);
        }
    }

    public PaymentResponse resolveReviewPayment(
            String orgHeader,
            UUID paymentId,
            ResolveReviewPaymentRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        return txHelper.resolveRequiresReviewPayment(
                tenant.organizationId(),
                paymentId,
                Boolean.TRUE.equals(request.approveSuccess()),
                request.providerReference(),
                request.reason(),
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.actorEmail(),
                clientIp
        );
    }

    @Transactional(readOnly = true)
    public PagedResponse<PaymentResponse> listPayments(
            String orgHeader,
            UUID customerId,
            UUID invoiceId,
            PaymentStatus status,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<PaymentEntity> rows = paymentRepository.searchPayments(
                tenant.organizationId(), customerId, invoiceId, status, pageable);
        return PagedResponse.from(rows.map(p -> PaymentMapper.toPaymentResponse(
                p, attemptRepository.findByPaymentIdOrderByAttemptNumberAsc(p.getId()))));
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPayment(String orgHeader, UUID paymentId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        return findPayment(tenant.organizationId(), paymentId)
                .orElseThrow(() -> new PaymentException(
                        PaymentErrorCode.PAYMENT_NOT_FOUND, "Payment " + paymentId + " was not found."));
    }

    @Transactional
    public InvoicePaymentOverviewResponse getInvoicePaymentOverview(String orgHeader, UUID invoiceId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        InvoiceResponse invoice = invoiceQueryApi.findInvoice(tenant.organizationId(), invoiceId)
                .orElseThrow(() -> new PaymentException(
                        PaymentErrorCode.INVOICE_NOT_FOUND, "Invoice " + invoiceId + " was not found."));
        InvoicePaymentStatusEntity statusEntity = standingCoordinator.ensureAndSyncInvoiceStatusLocked(
                invoice, null, null, clockProvider.now());
        CustomerAccountStandingCoordinator.CreditSlice slice = standingCoordinator.resolveCreditSlice(invoice);
        InvoicePaymentSummaryResponse summary = PaymentMapper.toInvoiceSummaryResponse(
                statusEntity, slice.appliedCreditTotal(), slice.receivableReductionCnTotal());

        List<PaymentResponse> payments = paymentRepository
                .findByOrganizationIdAndInvoiceIdOrderByCreatedAtDescIdDesc(tenant.organizationId(), invoiceId)
                .stream()
                .map(p -> PaymentMapper.toPaymentResponse(
                        p, attemptRepository.findByPaymentIdOrderByAttemptNumberAsc(p.getId())))
                .toList();

        DunningRecordResponse activeDunning = dunningRepository
                .findFirstByOrganizationIdAndInvoiceIdOrderByCreatedAtDesc(tenant.organizationId(), invoiceId)
                .map(d -> PaymentMapper.toDunningResponse(
                        d,
                        summary.outstandingAmount(),
                        retryRepository.findByDunningRecordIdOrderByRetryDayOffsetAsc(d.getId()),
                        dunningHistoryRepository.findByDunningRecordIdOrderByCreatedAtDescIdDesc(d.getId())
                ))
                .orElse(null);

        return new InvoicePaymentOverviewResponse(summary, payments, activeDunning);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PaymentResponse> findPayment(UUID organizationId, UUID paymentId) {
        return paymentRepository.findByIdAndOrganizationId(paymentId, organizationId)
                .map(p -> PaymentMapper.toPaymentResponse(
                        p, attemptRepository.findByPaymentIdOrderByAttemptNumberAsc(p.getId())));
    }

    @Override
    @Transactional
    public Optional<InvoicePaymentSummaryResponse> findInvoicePaymentSummary(UUID organizationId, UUID invoiceId) {
        return invoiceQueryApi.findInvoice(organizationId, invoiceId).map(invoice -> {
            InvoicePaymentStatusEntity synced = standingCoordinator.ensureAndSyncInvoiceStatusLocked(
                    invoice, null, null, clockProvider.now());
            CustomerAccountStandingCoordinator.CreditSlice slice = standingCoordinator.resolveCreditSlice(invoice);
            return PaymentMapper.toInvoiceSummaryResponse(
                    synced, slice.appliedCreditTotal(), slice.receivableReductionCnTotal());
        });
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerPaymentAccountResponse getCustomerPaymentAccount(UUID organizationId, UUID customerId) {
        List<DunningRecordEntity> openDunnings = dunningRepository.findOpenByCustomer(organizationId, customerId);
        long suspendedCount = openDunnings.stream().filter(d -> d.getState() == com.meterflow.payments.api.DunningState.SUSPENDED).count();
        long pastDueCount = openDunnings.stream().filter(d -> d.getState() != com.meterflow.payments.api.DunningState.SUSPENDED).count();

        Optional<CustomerPaymentAccountEntity> opt = accountRepository.findByOrganizationIdAndCustomerId(
                organizationId, customerId);
        if (opt.isEmpty()) {
            return new CustomerPaymentAccountResponse(
                    null, organizationId, customerId,
                    com.meterflow.payments.api.CustomerPaymentAccountStatus.ACTIVE,
                    openDunnings.size(), suspendedCount, pastDueCount, false,
                    null, null, null, null, null, null, clockProvider.now(), List.of()
            );
        }
        return PaymentMapper.toCustomerAccountResponse(
                opt.get(),
                suspendedCount,
                pastDueCount,
                accountHistoryRepository.findByOrganizationIdAndCustomerIdOrderByCreatedAtDescIdDesc(organizationId, customerId)
        );
    }

    private ProviderChargeResult invokeProviderSafely(com.meterflow.payments.api.ProviderChargeCommand command) {
        try {
            return paymentProvider.charge(command);
        } catch (RuntimeException ex) {
            log.warn("Payment provider threw runtime exception for payment {} attempt {}: {}",
                    command.paymentId(), command.attemptNumber(), ex.getMessage());
            return new ProviderChargeResult(
                    PaymentProviderOutcome.TEMPORARY_ERROR,
                    null,
                    "PROVIDER_EXCEPTION",
                    ex.getMessage() != null ? ex.getMessage() : "Payment provider execution error",
                    java.util.Map.of("exception", ex.getClass().getSimpleName()),
                    0L
            );
        }
    }

    public record InitiationResult(PaymentResponse payment, boolean idempotentReplay) {
    }
}
