package com.meterflow.payments;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.credits.api.CreditQueryApi;
import com.meterflow.credits.api.InvoiceCreditSummaryResponse;
import com.meterflow.customer.api.OrganizationAccessApi;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.customer.api.OrganizationSummary;
import com.meterflow.invoicing.api.InvoiceFinalizedEvent;
import com.meterflow.invoicing.api.InvoiceQueryApi;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.notification.application.NotificationOrganizationContextResolver;
import com.meterflow.notification.application.NotificationService;
import com.meterflow.notification.application.PaymentAndDunningNotificationListener;
import com.meterflow.notification.infrastructure.persistence.JdbcNotificationInsertHelper;
import com.meterflow.notification.infrastructure.persistence.NotificationJpaRepository;
import com.meterflow.payments.api.AccountPaymentStatusChangedEvent;
import com.meterflow.payments.api.CustomerPaymentAccountStatus;
import com.meterflow.payments.api.DunningEscalatedEvent;
import com.meterflow.payments.api.DunningResolvedEvent;
import com.meterflow.payments.api.DunningRetryExecutedEvent;
import com.meterflow.payments.api.DunningRetryScheduledEvent;
import com.meterflow.payments.api.DunningState;
import com.meterflow.payments.api.InitiatePaymentRequest;
import com.meterflow.payments.api.InvoicePaymentStatus;
import com.meterflow.payments.api.PaymentFailedEvent;
import com.meterflow.payments.api.PaymentProvider;
import com.meterflow.payments.api.PaymentProviderOutcome;
import com.meterflow.payments.api.PaymentResponse;
import com.meterflow.payments.api.PaymentRetryStatus;
import com.meterflow.payments.api.PaymentStatus;
import com.meterflow.payments.api.PaymentSucceededEvent;
import com.meterflow.payments.api.ProviderChargeCommand;
import com.meterflow.payments.api.ProviderChargeResult;
import com.meterflow.payments.api.ResolveReviewPaymentRequest;
import com.meterflow.payments.application.CustomerAccountStandingCoordinator;
import com.meterflow.payments.application.DunningService;
import com.meterflow.payments.application.MeterFlowPaymentProperties;
import com.meterflow.payments.application.PaymentExecutionService;
import com.meterflow.payments.application.PaymentMetrics;
import com.meterflow.payments.application.PaymentOrganizationContextResolver;
import com.meterflow.payments.application.PaymentTransactionHelper;
import com.meterflow.payments.application.SingleDunningRetryExecutor;
import com.meterflow.payments.domain.AccountStandingEvaluator;
import com.meterflow.payments.domain.DunningSchedulePolicy;
import com.meterflow.payments.domain.DunningStateMachine;
import com.meterflow.payments.domain.InvoicePayableCalculator;
import com.meterflow.payments.domain.PaymentErrorCode;
import com.meterflow.payments.domain.PaymentException;
import com.meterflow.payments.domain.PaymentStateMachine;
import com.meterflow.payments.infrastructure.MockPaymentProvider;
import com.meterflow.payments.infrastructure.MockPaymentScenarioRegistry;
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
import com.meterflow.payments.infrastructure.persistence.PaymentAttemptEntity;
import com.meterflow.payments.infrastructure.persistence.PaymentAttemptJpaRepository;
import com.meterflow.payments.infrastructure.persistence.PaymentEntity;
import com.meterflow.payments.infrastructure.persistence.PaymentJpaRepository;
import com.meterflow.payments.infrastructure.persistence.PaymentRetryEntity;
import com.meterflow.payments.infrastructure.persistence.PaymentRetryJpaRepository;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.exception.InfrastructureErrorCode;
import com.meterflow.shared.exception.MeterFlowException;
import com.meterflow.subscription.api.SubscriptionStatus;
import com.meterflow.subscription.application.SubscriptionDunningCommandService;
import com.meterflow.subscription.application.SubscriptionHistoryRecorder;
import com.meterflow.subscription.domain.SubscriptionStateMachine;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionEntity;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionHistoryJpaRepository;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionJpaRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * End-to-end stateful workflow tests verifying deterministic Day 1 / Day 3 / Day 7 clock-travel
 * dunning execution, subscription/account suspension & conservative multi-invoice reactivation,
 * idempotent manual/partial payment, REQUIRES_REVIEW handling, credit settlement recovery,
 * non-transactional PaymentProvider invocation, and full dunning stage notifications.
 */
class PaymentsAndDunningWorkflowTest {

    private final UUID orgId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();
    private final UUID actorUserId = UUID.randomUUID();

    private final Map<UUID, InvoiceResponse> invoices = new ConcurrentHashMap<>();
    private final Map<UUID, InvoiceCreditSummaryResponse> creditSummaries = new ConcurrentHashMap<>();
    private final Map<UUID, SubscriptionEntity> subscriptions = new ConcurrentHashMap<>();
    private final Map<UUID, CustomerPaymentAccountEntity> accounts = new ConcurrentHashMap<>();
    private final List<CustomerPaymentStatusHistoryEntity> accountHistory = new ArrayList<>();
    private final Map<UUID, InvoicePaymentStatusEntity> invoicePaymentStatuses = new ConcurrentHashMap<>();
    private final Map<UUID, PaymentEntity> payments = new ConcurrentHashMap<>();
    private final Map<UUID, PaymentAttemptEntity> attempts = new ConcurrentHashMap<>();
    private final Map<UUID, DunningRecordEntity> dunnings = new ConcurrentHashMap<>();
    private final Map<UUID, PaymentRetryEntity> retries = new ConcurrentHashMap<>();
    private final List<DunningHistoryEntity> dunningHistory = new ArrayList<>();
    private final Set<String> notificationDedupKeys = ConcurrentHashMap.newKeySet();

    private AtomicReference<Instant> clockNow;
    private ClockProvider clockProvider;
    private MockPaymentScenarioRegistry scenarioRegistry;
    private MockPaymentProvider mockPaymentProvider;
    private AtomicBoolean providerSawOpenTransaction;

    private PaymentExecutionService paymentExecutionService;
    private DunningService dunningService;
    private CustomerAccountStandingCoordinator standingCoordinator;
    private NotificationService notificationService;
    private PaymentAndDunningNotificationListener notificationListener;
    private JdbcNotificationInsertHelper notificationInsertHelper;

    @BeforeEach
    void setUp() {
        invoices.clear();
        creditSummaries.clear();
        subscriptions.clear();
        accounts.clear();
        accountHistory.clear();
        invoicePaymentStatuses.clear();
        payments.clear();
        attempts.clear();
        dunnings.clear();
        retries.clear();
        dunningHistory.clear();
        notificationDedupKeys.clear();

        clockNow = new AtomicReference<>(Instant.parse("2026-07-01T00:00:00Z"));
        clockProvider = () -> clockNow.get();

        MeterFlowPaymentProperties properties = new MeterFlowPaymentProperties(
                true, true, "MOCK_PROVIDER", Duration.ofDays(30),
                new MeterFlowPaymentProperties.DunningConfig(List.of(1, 3, 7), false, 5000L, 50),
                new MeterFlowPaymentProperties.MockConfig(PaymentProviderOutcome.SUCCEEDED, false)
        );

        scenarioRegistry = new MockPaymentScenarioRegistry(properties);
        mockPaymentProvider = new MockPaymentProvider(scenarioRegistry);
        providerSawOpenTransaction = new AtomicBoolean(false);
        PaymentProvider verifyingProvider = new PaymentProvider() {
            @Override
            public String providerName() {
                return mockPaymentProvider.providerName();
            }

            @Override
            public ProviderChargeResult charge(ProviderChargeCommand command) {
                if (TransactionSynchronizationManager.isActualTransactionActive()) {
                    providerSawOpenTransaction.set(true);
                }
                return mockPaymentProvider.charge(command);
            }
        };

        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        JdbcPaymentsLockHelper lockHelper = mock(JdbcPaymentsLockHelper.class);
        org.mockito.Mockito.doAnswer(inv -> {
            UUID oid = inv.getArgument(0);
            UUID cid = inv.getArgument(1);
            Instant now = inv.getArgument(2);
            boolean exists = accounts.values().stream()
                    .anyMatch(a -> a.getOrganizationId().equals(oid) && a.getCustomerId().equals(cid));
            if (!exists) {
                UUID id = com.meterflow.shared.api.UuidV7Generator.next();
                accounts.put(id, new CustomerPaymentAccountEntity(id, oid, cid, now));
            }
            return null;
        }).when(lockHelper).ensureCustomerPaymentAccountExists(any(), any(), any());

        org.mockito.Mockito.doAnswer(inv -> {
            UUID invId = inv.getArgument(0);
            UUID oid = inv.getArgument(1);
            UUID cid = inv.getArgument(2);
            UUID subId = inv.getArgument(3);
            CurrencyCode curr = CurrencyCode.valueOf(inv.getArgument(4));
            BigDecimal grandTotal = inv.getArgument(5);
            BigDecimal afterCredits = inv.getArgument(6);
            InvoicePaymentStatus initStatus = InvoicePaymentStatus.valueOf(inv.getArgument(7));
            Instant dueDate = inv.getArgument(8);
            Instant now = inv.getArgument(9);
            invoicePaymentStatuses.computeIfAbsent(invId, k -> new InvoicePaymentStatusEntity(
                    invId, oid, cid, subId, curr, grandTotal, afterCredits,
                    BigDecimal.ZERO.setScale(curr.minorUnitScale()), afterCredits, initStatus, dueDate, null, now));
            return null;
        }).when(lockHelper).ensureInvoicePaymentStatusExists(any(), any(), any(), any(), anyString(), any(), any(), anyString(), any(), any());

        CurrentActorAccessor currentActorAccessor = mock(CurrentActorAccessor.class);
        when(currentActorAccessor.getRequiredActor())
                .thenReturn(new AuthenticatedActor(actorUserId, "billing@acme.io", PlatformRole.USER));

        OrganizationAccessApi orgAccessApi = mock(OrganizationAccessApi.class);
        when(orgAccessApi.findActiveOrganizationIds(actorUserId)).thenReturn(List.of(orgId));
        when(orgAccessApi.requirePermission(eq(orgId), any(OrganizationPermission.class)))
                .thenReturn(OrganizationRole.OWNER);
        when(orgAccessApi.requireActiveOrganization(orgId))
                .thenReturn(new OrganizationSummary(orgId, "Acme", "Acme Inc", "acme",
                        "ACTIVE", "billing@acme.io", null, "US", "UTC",
                        OrganizationRole.OWNER, clockNow.get()));

        InvoiceQueryApi invoiceQueryApi = mock(InvoiceQueryApi.class);
        when(invoiceQueryApi.findInvoice(any(), any())).thenAnswer(inv -> {
            UUID oid = inv.getArgument(0);
            UUID invId = inv.getArgument(1);
            return Optional.ofNullable(invoices.get(invId)).filter(i -> i.organizationId().equals(oid));
        });

        CreditQueryApi creditQueryApi = mock(CreditQueryApi.class);
        when(creditQueryApi.findInvoiceCreditSummary(any(), any()))
                .thenAnswer(inv -> Optional.ofNullable(creditSummaries.get(inv.getArgument(1))));

        SubscriptionJpaRepository subRepo = mockSubscriptionRepository();
        SubscriptionHistoryJpaRepository subHistoryRepo = mock(SubscriptionHistoryJpaRepository.class);
        AuditRecorder auditRecorder = mock(AuditRecorder.class);
        OutboxWriter outboxWriter = mock(OutboxWriter.class);
        NotificationJpaRepository notifRepo = mock(NotificationJpaRepository.class);
        notificationInsertHelper = mock(JdbcNotificationInsertHelper.class);
        when(notificationInsertHelper.tryInsertInAppNotification(
                any(), any(), any(), any(), anyString(), anyString(), anyString(), anyMap(), any()))
                .thenAnswer(inv -> {
                    UUID oid = inv.getArgument(1);
                    UUID srcEventId = inv.getArgument(3);
                    String key = oid + ":" + srcEventId + ":IN_APP";
                    return notificationDedupKeys.add(key) ? Optional.of(inv.getArgument(0)) : Optional.empty();
                });

        notificationService = new NotificationService(
                notifRepo, notificationInsertHelper,
                new NotificationOrganizationContextResolver(currentActorAccessor, orgAccessApi),
                clockProvider
        );
        notificationListener = new PaymentAndDunningNotificationListener(notificationService);

        ApplicationEventPublisher eventPublisher = event -> {
            if (event instanceof PaymentSucceededEvent e) notificationListener.onPaymentSucceeded(e);
            else if (event instanceof PaymentFailedEvent e) notificationListener.onPaymentFailed(e);
            else if (event instanceof DunningRetryScheduledEvent e) notificationListener.onDunningRetryScheduled(e);
            else if (event instanceof DunningRetryExecutedEvent e) notificationListener.onDunningRetryExecuted(e);
            else if (event instanceof DunningEscalatedEvent e) notificationListener.onDunningEscalated(e);
            else if (event instanceof DunningResolvedEvent e) notificationListener.onDunningResolved(e);
            else if (event instanceof AccountPaymentStatusChangedEvent e) notificationListener.onAccountPaymentStatusChanged(e);
        };

        SubscriptionDunningCommandService subscriptionDunningApi = new SubscriptionDunningCommandService(
                subRepo, new SubscriptionStateMachine(),
                new SubscriptionHistoryRecorder(subHistoryRepo, clockProvider),
                auditRecorder, eventPublisher, clockProvider
        );

        CustomerPaymentAccountJpaRepository accountRepo = mockAccountRepository();
        CustomerPaymentStatusHistoryJpaRepository accountHistoryRepo = mockAccountHistoryRepository();
        InvoicePaymentStatusJpaRepository ipsRepo = mockInvoicePaymentStatusRepository();
        PaymentJpaRepository payRepo = mockPaymentRepository();
        PaymentAttemptJpaRepository attemptRepo = mockAttemptRepository();
        DunningRecordJpaRepository dunningRepo = mockDunningRepository();
        PaymentRetryJpaRepository retryRepo = mockRetryRepository();
        DunningHistoryJpaRepository dunningHistoryRepo = mockDunningHistoryRepository();

        PaymentMetrics metrics = new PaymentMetrics(new SimpleMeterRegistry());
        InvoicePayableCalculator payableCalc = new InvoicePayableCalculator();

        standingCoordinator = new CustomerAccountStandingCoordinator(
                accountRepo, accountHistoryRepo, dunningRepo, retryRepo, dunningHistoryRepo,
                ipsRepo, payRepo, lockHelper, invoiceQueryApi, creditQueryApi,
                subscriptionDunningApi, payableCalc, new AccountStandingEvaluator(),
                new DunningStateMachine(), eventPublisher, outboxWriter, auditRecorder, metrics, clockProvider
        );

        PaymentTransactionHelper txHelper = new PaymentTransactionHelper(
                jdbcTemplate, invoiceQueryApi, creditQueryApi, subscriptionDunningApi,
                payRepo, attemptRepo, dunningRepo, retryRepo, standingCoordinator,
                payableCalc, new PaymentStateMachine(), new DunningStateMachine(),
                new DunningSchedulePolicy(), auditRecorder, outboxWriter, eventPublisher,
                clockProvider, metrics, properties
        );

        PaymentOrganizationContextResolver contextResolver =
                new PaymentOrganizationContextResolver(currentActorAccessor, orgAccessApi);

        paymentExecutionService = new PaymentExecutionService(
                contextResolver, txHelper, standingCoordinator, verifyingProvider, invoiceQueryApi,
                payRepo, attemptRepo, dunningRepo, retryRepo, dunningHistoryRepo,
                accountRepo, accountHistoryRepo, properties, metrics, clockProvider
        );

        SingleDunningRetryExecutor singleRetryExecutor = new SingleDunningRetryExecutor(txHelper, verifyingProvider);
        dunningService = new DunningService(
                contextResolver, dunningRepo, retryRepo, dunningHistoryRepo, accountRepo,
                accountHistoryRepo, ipsRepo, standingCoordinator, singleRetryExecutor,
                paymentExecutionService, new DunningStateMachine(), subscriptionDunningApi,
                auditRecorder, outboxWriter, eventPublisher, clockProvider, properties
        );
    }

    @Test
    void executesFullDay1Day3Day7ClockTravelDunningLifecycleSuspensionAndReactivation() {
        UUID subId = registerSubscription(SubscriptionStatus.ACTIVE);
        InvoiceResponse inv = registerFinalizedInvoice(subId, new BigDecimal("120.00"), CurrencyCode.USD);

        // Attempt 1..4 fail on INV-1 (initial auto-collect + Day 1 + Day 3 + Day 7)
        for (int attempt = 1; attempt <= 4; attempt++) {
            scenarioRegistry.registerRule(inv.id(), null, null, attempt,
                    attempt == 3 ? PaymentProviderOutcome.TEMPORARY_ERROR : PaymentProviderOutcome.INSUFFICIENT_FUNDS,
                    "Simulated decline #" + attempt);
        }

        // Day 0 finalization triggers auto collection attempt #1 -> FAILS -> PAST_DUE + Day 1, 3, 7 schedule
        paymentExecutionService.handleFinalizedInvoiceCollection(toFinalizedEvent(inv));

        assertThat(providerSawOpenTransaction.get()).isFalse();
        assertThat(subscriptions.get(subId).getStatus()).isEqualTo(SubscriptionStatus.PAST_DUE);
        assertThat(subscriptions.get(subId).isUsageEligible()).isTrue();
        assertThat(dunningService.getCustomerAccount(orgId.toString(), customerId).paymentStatus())
                .isEqualTo(CustomerPaymentAccountStatus.PAST_DUE);

        var overviewDay0 = paymentExecutionService.getInvoicePaymentOverview(orgId.toString(), inv.id());
        assertThat(overviewDay0.summary().paymentStatus()).isEqualTo(InvoicePaymentStatus.PAST_DUE);
        assertThat(overviewDay0.summary().outstandingAmount()).isEqualByComparingTo("120.00");
        assertThat(overviewDay0.activeDunning().retries()).hasSize(3);
        assertThat(overviewDay0.activeDunning().retries().get(0).scheduledAt())
                .isEqualTo(Instant.parse("2026-07-02T00:00:00Z"));
        assertThat(overviewDay0.activeDunning().retries().get(1).scheduledAt())
                .isEqualTo(Instant.parse("2026-07-04T00:00:00Z"));
        assertThat(overviewDay0.activeDunning().retries().get(2).scheduledAt())
                .isEqualTo(Instant.parse("2026-07-08T00:00:00Z"));

        // T0 + 23h -> zero due retries executed
        clockNow.set(Instant.parse("2026-07-01T23:00:00Z"));
        assertThat(dunningService.runDueRetriesGlobally().executedCount()).isZero();

        // Day 1 (T0 + 24h) -> executes Attempt #2 (FAILS), keeps account PAST_DUE
        clockNow.set(Instant.parse("2026-07-02T00:00:00Z"));
        var day1Batch = dunningService.runDueRetriesGlobally();
        assertThat(day1Batch.executedCount()).isEqualTo(1);
        assertThat(day1Batch.failedRetryCount()).isEqualTo(1);
        assertThat(dunningService.getDunningRecord(orgId.toString(), overviewDay0.activeDunning().id()).currentStep())
                .isEqualTo(1);

        // Day 3 (T0 + 72h) -> executes Attempt #3 (FAILS)
        clockNow.set(Instant.parse("2026-07-04T00:00:00Z"));
        var day3Batch = dunningService.runDueRetriesGlobally();
        assertThat(day3Batch.executedCount()).isEqualTo(1);
        assertThat(day3Batch.failedRetryCount()).isEqualTo(1);
        assertThat(dunningService.getDunningRecord(orgId.toString(), overviewDay0.activeDunning().id()).currentStep())
                .isEqualTo(3);

        // Day 7 (T0 + 168h) -> executes Attempt #4 (FAILS) -> SUSPENDS Dunning, Customer Account & Subscription!
        clockNow.set(Instant.parse("2026-07-08T00:00:00Z"));
        var day7Batch = dunningService.runDueRetriesGlobally();
        assertThat(day7Batch.executedCount()).isEqualTo(1);
        assertThat(day7Batch.suspendedCount()).isEqualTo(1);
        assertThat(subscriptions.get(subId).getStatus()).isEqualTo(SubscriptionStatus.SUSPENDED);
        assertThat(subscriptions.get(subId).isUsageEligible()).isFalse();
        assertThat(dunningService.getCustomerAccount(orgId.toString(), customerId).paymentStatus())
                .isEqualTo(CustomerPaymentAccountStatus.SUSPENDED);
        assertThat(paymentExecutionService.getInvoicePaymentOverview(orgId.toString(), inv.id())
                .summary().paymentStatus()).isEqualTo(InvoicePaymentStatus.SUSPENDED);

        // Now customer fixes funding method -> clear invoice failure rule and pay manually
        scenarioRegistry.clearAll();
        var manualPay = paymentExecutionService.initiateInvoicePayment(
                orgId.toString(), inv.id(), "manual-recover-1",
                new InitiatePaymentRequest(null, CurrencyCode.USD, "tok_visa_recovered", "Customer updated card"),
                "127.0.0.1"
        );
        assertThat(manualPay.payment().status()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(paymentExecutionService.getInvoicePaymentOverview(orgId.toString(), inv.id())
                .summary().paymentStatus()).isEqualTo(InvoicePaymentStatus.PAID);
        assertThat(dunningService.getDunningRecord(orgId.toString(), overviewDay0.activeDunning().id()).state())
                .isEqualTo(DunningState.RECOVERED);
        assertThat(dunningService.getCustomerAccount(orgId.toString(), customerId).paymentStatus())
                .isEqualTo(CustomerPaymentAccountStatus.ACTIVE);
        assertThat(subscriptions.get(subId).getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscriptions.get(subId).isUsageEligible()).isTrue();

        // Notifications verified at initial failure, retry scheduling, retry execution, suspension, recovery & reactivation
        assertThat(notificationDedupKeys).hasSizeGreaterThanOrEqualTo(6);
    }

    @Test
    void enforcesMultiInvoiceConservativeReactivationCreditRecoveryPartialPayAndReviewFlows() {
        UUID sub1 = registerSubscription(SubscriptionStatus.ACTIVE);
        UUID sub2 = registerSubscription(SubscriptionStatus.ACTIVE);
        InvoiceResponse inv1 = registerFinalizedInvoice(sub1, new BigDecimal("100.00"), CurrencyCode.USD);
        InvoiceResponse inv2 = registerFinalizedInvoice(sub2, new BigDecimal("80.00"), CurrencyCode.USD);

        // Both invoices fail initially -> both enter PAST_DUE
        scenarioRegistry.registerRule(inv1.id(), null, null, 1, PaymentProviderOutcome.DECLINED, "Fail 1");
        scenarioRegistry.registerRule(inv2.id(), null, null, 1, PaymentProviderOutcome.DECLINED, "Fail 2");
        paymentExecutionService.handleFinalizedInvoiceCollection(toFinalizedEvent(inv1));
        paymentExecutionService.handleFinalizedInvoiceCollection(toFinalizedEvent(inv2));

        assertThat(dunningService.getCustomerAccount(orgId.toString(), customerId).activeDunningCount()).isEqualTo(2);

        // Clear rules and settle INV-1 via partial payment 40.00 + remaining 60.00
        scenarioRegistry.clearAll();
        var partial1 = paymentExecutionService.initiateInvoicePayment(
                orgId.toString(), inv1.id(), "part-40",
                new InitiatePaymentRequest(new BigDecimal("40.00"), CurrencyCode.USD, "tok_visa_1", "Partial payment"),
                "127.0.0.1"
        );
        assertThat(partial1.payment().status()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(paymentExecutionService.getInvoicePaymentOverview(orgId.toString(), inv1.id())
                .summary().outstandingAmount()).isEqualByComparingTo("60.00");

        // Overpaying remaining 60.00 rejected cleanly
        assertThatThrownBy(() -> paymentExecutionService.initiateInvoicePayment(
                orgId.toString(), inv1.id(), "overpay-61",
                new InitiatePaymentRequest(new BigDecimal("61.00"), CurrencyCode.USD, "tok_visa_1", "Overpay"),
                "127.0.0.1"
        )).isInstanceOf(PaymentException.class)
                .extracting(ex -> ((PaymentException) ex).getErrorCode())
                .isEqualTo(PaymentErrorCode.PAYMENT_EXCEEDS_OUTSTANDING_BALANCE);

        // Finish paying INV-1 (60.00): INV-1 RECOVERED, but customer account STILL PAST_DUE because INV-2 is unresolved!
        paymentExecutionService.initiateInvoicePayment(
                orgId.toString(), inv1.id(), "part-60",
                new InitiatePaymentRequest(new BigDecimal("60.00"), CurrencyCode.USD, "tok_visa_1", "Remainder"),
                "127.0.0.1"
        );
        var accountAfterInv1 = dunningService.getCustomerAccount(orgId.toString(), customerId);
        assertThat(accountAfterInv1.paymentStatus()).isEqualTo(CustomerPaymentAccountStatus.PAST_DUE);
        assertThat(accountAfterInv1.activeDunningCount()).isEqualTo(1);
        assertThat(subscriptions.get(sub2).getStatus()).isEqualTo(SubscriptionStatus.PAST_DUE);

        // Settle INV-2 using a Phase 8 Credit / Credit Note application -> CREDIT_RECOVERY closes INV-2 & reactivates!
        creditSummaries.put(inv2.id(), new InvoiceCreditSummaryResponse(
                inv2.id(), orgId, customerId, CurrencyCode.USD,
                new BigDecimal("80.00"), BigDecimal.ZERO, new BigDecimal("80.00"),
                new BigDecimal("80.00"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, clockNow.get()
        ));
        standingCoordinator.syncInvoiceByCreditChange(orgId, inv2.id(), "Full credit applied");

        var accountAfterInv2 = dunningService.getCustomerAccount(orgId.toString(), customerId);
        assertThat(accountAfterInv2.paymentStatus()).isEqualTo(CustomerPaymentAccountStatus.ACTIVE);
        assertThat(accountAfterInv2.activeDunningCount()).isZero();
        assertThat(subscriptions.get(sub1).getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscriptions.get(sub2).getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);

        // Verify remaining INV-2 retries were cancelled upon credit recovery
        var dunningInv2 = dunningService.listDunningRecords(orgId.toString(), customerId, inv2.id(), null, 0, 10)
                .content().get(0);
        assertThat(dunningInv2.state()).isEqualTo(DunningState.RECOVERED);
        assertThat(dunningInv2.retries()).allSatisfy(r -> assertThat(r.status()).isEqualTo(PaymentRetryStatus.CANCELLED));
    }

    @Test
    void enforcesIdempotencyConflictAndTimeoutRequiresReviewResolution() {
        UUID subId = registerSubscription(SubscriptionStatus.ACTIVE);
        InvoiceResponse inv = registerFinalizedInvoice(subId, new BigDecimal("75.00"), CurrencyCode.BDT);

        // Provider timeout moves payment into REQUIRES_REVIEW
        var timeoutPay = paymentExecutionService.initiateInvoicePayment(
                orgId.toString(), inv.id(), "idem-to-1",
                new InitiatePaymentRequest(new BigDecimal("75.00"), CurrencyCode.BDT, "tok_timeout", "Timeout check"),
                "127.0.0.1"
        );
        assertThat(timeoutPay.idempotentReplay()).isFalse();
        assertThat(timeoutPay.payment().status()).isEqualTo(PaymentStatus.REQUIRES_REVIEW);

        // Same Idempotency-Key + same payload replays cleanly
        var replay = paymentExecutionService.initiateInvoicePayment(
                orgId.toString(), inv.id(), "idem-to-1",
                new InitiatePaymentRequest(new BigDecimal("75.00"), CurrencyCode.BDT, "tok_timeout", "Timeout check"),
                "127.0.0.1"
        );
        assertThat(replay.idempotentReplay()).isTrue();
        assertThat(replay.payment().id()).isEqualTo(timeoutPay.payment().id());

        // Same Idempotency-Key + different amount -> IDEMPOTENCY_CONFLICT
        assertThatThrownBy(() -> paymentExecutionService.initiateInvoicePayment(
                orgId.toString(), inv.id(), "idem-to-1",
                new InitiatePaymentRequest(new BigDecimal("50.00"), CurrencyCode.BDT, "tok_timeout", "Different amount"),
                "127.0.0.1"
        )).isInstanceOf(MeterFlowException.class)
                .extracting(ex -> ((MeterFlowException) ex).getErrorCode())
                .isEqualTo(PaymentErrorCode.IDEMPOTENCY_CONFLICT);

        // Different Idempotency-Key while REQUIRES_REVIEW is active -> PAYMENT_ALREADY_IN_FLIGHT
        assertThatThrownBy(() -> paymentExecutionService.initiateInvoicePayment(
                orgId.toString(), inv.id(), "idem-to-2",
                new InitiatePaymentRequest(new BigDecimal("75.00"), CurrencyCode.BDT, "tok_visa_ok", "Second attempt"),
                "127.0.0.1"
        )).isInstanceOf(PaymentException.class)
                .extracting(ex -> ((PaymentException) ex).getErrorCode())
                .isEqualTo(PaymentErrorCode.PAYMENT_ALREADY_IN_FLIGHT);

        // Resolve REQUIRES_REVIEW as SUCCEEDED
        PaymentResponse resolved = paymentExecutionService.resolveReviewPayment(
                orgId.toString(),
                timeoutPay.payment().id(),
                new ResolveReviewPaymentRequest(true, "bank_tx_991", "Bank confirmed settlement"),
                "127.0.0.1"
        );
        assertThat(resolved.status()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(resolved.providerPaymentRef()).isEqualTo("bank_tx_991");
        assertThat(resolved.attempts()).hasSize(2);
    }

    private UUID registerSubscription(SubscriptionStatus status) {
        UUID subId = com.meterflow.shared.api.UuidV7Generator.next();
        Instant now = clockNow.get();
        SubscriptionEntity entity = new SubscriptionEntity(
                subId, orgId, customerId, UUID.randomUUID(), UUID.randomUUID(),
                CurrencyCode.USD, BillingCycle.MONTHLY, status, 1, true,
                1, now, now, now, now.plusSeconds(2592000), now.plusSeconds(2592000),
                null, null, false, true, now, now
        );
        subscriptions.put(subId, entity);
        return subId;
    }

    private InvoiceResponse registerFinalizedInvoice(UUID subId, BigDecimal amount, CurrencyCode currency) {
        UUID invId = com.meterflow.shared.api.UuidV7Generator.next();
        Instant now = clockNow.get();
        InvoiceResponse inv = new InvoiceResponse(
                invId, "INV-2026-" + invId.toString().substring(0, 6), orgId, customerId,
                subId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), currency, InvoiceStatus.FINALIZED,
                now.minusSeconds(2592000), now, now, now.plusSeconds(1209600),
                amount, BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2), amount,
                "HALF_EVEN", now, 0L, now, now
        );
        invoices.put(invId, inv);
        return inv;
    }

    private InvoiceFinalizedEvent toFinalizedEvent(InvoiceResponse inv) {
        return new InvoiceFinalizedEvent(
                inv.id(), inv.invoiceNumber(), inv.organizationId(), inv.customerId(),
                inv.subscriptionId(), inv.subscriptionPeriodId(), inv.currency(),
                inv.subtotalAmount(), inv.taxTotalAmount(), inv.grandTotalAmount(),
                inv.issueDate(), inv.dueDate(), inv.finalizedAt()
        );
    }

    private SubscriptionJpaRepository mockSubscriptionRepository() {
        SubscriptionJpaRepository repo = mock(SubscriptionJpaRepository.class);
        when(repo.findForUpdateByIdAndOrganizationId(any(), any())).thenAnswer(inv -> {
            UUID sid = inv.getArgument(0);
            UUID oid = inv.getArgument(1);
            return Optional.ofNullable(subscriptions.get(sid)).filter(s -> s.getOrganizationId().equals(oid));
        });
        when(repo.findForUpdateCustomerBillableSubscriptions(any(), any())).thenAnswer(inv -> {
            UUID oid = inv.getArgument(0);
            UUID cid = inv.getArgument(1);
            return subscriptions.values().stream()
                    .filter(s -> s.getOrganizationId().equals(oid) && s.getCustomerId().equals(cid))
                    .filter(s -> s.getStatus() == SubscriptionStatus.ACTIVE
                            || s.getStatus() == SubscriptionStatus.PAST_DUE
                            || s.getStatus() == SubscriptionStatus.SUSPENDED)
                    .toList();
        });
        when(repo.saveAndFlush(any())).thenAnswer(inv -> {
            SubscriptionEntity e = inv.getArgument(0);
            subscriptions.put(e.getId(), e);
            return e;
        });
        return repo;
    }

    private CustomerPaymentAccountJpaRepository mockAccountRepository() {
        CustomerPaymentAccountJpaRepository repo = mock(CustomerPaymentAccountJpaRepository.class);
        when(repo.findByOrganizationIdAndCustomerId(any(), any())).thenAnswer(inv -> {
            UUID oid = inv.getArgument(0);
            UUID cid = inv.getArgument(1);
            return accounts.values().stream()
                    .filter(a -> a.getOrganizationId().equals(oid) && a.getCustomerId().equals(cid))
                    .findFirst();
        });
        when(repo.findForUpdate(any(), any())).thenAnswer(inv -> {
            UUID oid = inv.getArgument(0);
            UUID cid = inv.getArgument(1);
            return accounts.values().stream()
                    .filter(a -> a.getOrganizationId().equals(oid) && a.getCustomerId().equals(cid))
                    .findFirst();
        });
        when(repo.saveAndFlush(any())).thenAnswer(inv -> {
            CustomerPaymentAccountEntity e = inv.getArgument(0);
            accounts.put(e.getId(), e);
            return e;
        });
        return repo;
    }

    private CustomerPaymentStatusHistoryJpaRepository mockAccountHistoryRepository() {
        CustomerPaymentStatusHistoryJpaRepository repo = mock(CustomerPaymentStatusHistoryJpaRepository.class);
        when(repo.findByOrganizationIdAndCustomerIdOrderByCreatedAtDescIdDesc(any(), any()))
                .thenAnswer(inv -> {
                    UUID oid = inv.getArgument(0);
                    UUID cid = inv.getArgument(1);
                    return accountHistory.stream()
                            .filter(h -> h.getOrganizationId().equals(oid) && h.getCustomerId().equals(cid))
                            .sorted(Comparator.comparing(CustomerPaymentStatusHistoryEntity::getCreatedAt).reversed())
                            .toList();
                });
        when(repo.saveAndFlush(any())).thenAnswer(inv -> {
            CustomerPaymentStatusHistoryEntity e = inv.getArgument(0);
            accountHistory.add(e);
            return e;
        });
        return repo;
    }

    private InvoicePaymentStatusJpaRepository mockInvoicePaymentStatusRepository() {
        InvoicePaymentStatusJpaRepository repo = mock(InvoicePaymentStatusJpaRepository.class);
        when(repo.findByInvoiceIdAndOrganizationId(any(), any())).thenAnswer(inv -> {
            UUID invId = inv.getArgument(0);
            UUID oid = inv.getArgument(1);
            return Optional.ofNullable(invoicePaymentStatuses.get(invId)).filter(e -> e.getOrganizationId().equals(oid));
        });
        when(repo.findForUpdateByInvoiceIdAndOrganizationId(any(), any())).thenAnswer(inv -> {
            UUID invId = inv.getArgument(0);
            UUID oid = inv.getArgument(1);
            return Optional.ofNullable(invoicePaymentStatuses.get(invId)).filter(e -> e.getOrganizationId().equals(oid));
        });
        when(repo.saveAndFlush(any())).thenAnswer(inv -> {
            InvoicePaymentStatusEntity e = inv.getArgument(0);
            invoicePaymentStatuses.put(e.getInvoiceId(), e);
            return e;
        });
        return repo;
    }

    private PaymentJpaRepository mockPaymentRepository() {
        PaymentJpaRepository repo = mock(PaymentJpaRepository.class);
        when(repo.findByIdAndOrganizationId(any(), any())).thenAnswer(inv -> {
            UUID id = inv.getArgument(0);
            UUID oid = inv.getArgument(1);
            return Optional.ofNullable(payments.get(id)).filter(p -> p.getOrganizationId().equals(oid));
        });
        when(repo.findForUpdateByIdAndOrganizationId(any(), any())).thenAnswer(inv -> {
            UUID id = inv.getArgument(0);
            UUID oid = inv.getArgument(1);
            return Optional.ofNullable(payments.get(id)).filter(p -> p.getOrganizationId().equals(oid));
        });
        when(repo.findByOrganizationIdAndIdempotencyKey(any(), any())).thenAnswer(inv -> {
            UUID oid = inv.getArgument(0);
            String key = inv.getArgument(1);
            return payments.values().stream()
                    .filter(p -> p.getOrganizationId().equals(oid) && key.equals(p.getIdempotencyKey()))
                    .findFirst();
        });
        when(repo.findByOrganizationIdAndInvoiceIdOrderByCreatedAtDescIdDesc(any(), any())).thenAnswer(inv -> {
            UUID oid = inv.getArgument(0);
            UUID iid = inv.getArgument(1);
            return payments.values().stream()
                    .filter(p -> p.getOrganizationId().equals(oid) && p.getInvoiceId().equals(iid))
                    .sorted(Comparator.comparing(PaymentEntity::getCreatedAt).reversed())
                    .toList();
        });
        when(repo.findFirstByOrganizationIdAndInvoiceIdAndStatusInOrderByCreatedAtDesc(any(), any(), any()))
                .thenAnswer(inv -> {
                    UUID oid = inv.getArgument(0);
                    UUID iid = inv.getArgument(1);
                    Collection<PaymentStatus> statuses = inv.getArgument(2);
                    return payments.values().stream()
                            .filter(p -> p.getOrganizationId().equals(oid)
                                    && p.getInvoiceId().equals(iid)
                                    && statuses.contains(p.getStatus()))
                            .findFirst();
                });
        when(repo.sumSettledAmountForInvoice(any(), any())).thenAnswer(inv -> {
            UUID oid = inv.getArgument(0);
            UUID iid = inv.getArgument(1);
            return payments.values().stream()
                    .filter(p -> p.getOrganizationId().equals(oid)
                            && p.getInvoiceId().equals(iid)
                            && p.getStatus() == PaymentStatus.SUCCEEDED)
                    .map(PaymentEntity::getAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        });
        when(repo.saveAndFlush(any())).thenAnswer(inv -> {
            PaymentEntity e = inv.getArgument(0);
            payments.put(e.getId(), e);
            return e;
        });
        return repo;
    }

    private PaymentAttemptJpaRepository mockAttemptRepository() {
        PaymentAttemptJpaRepository repo = mock(PaymentAttemptJpaRepository.class);
        when(repo.findById(any())).thenAnswer(inv -> Optional.ofNullable(attempts.get(inv.getArgument(0))));
        when(repo.findByPaymentIdOrderByAttemptNumberAsc(any())).thenAnswer(inv -> {
            UUID pid = inv.getArgument(0);
            return attempts.values().stream()
                    .filter(a -> a.getPaymentId().equals(pid))
                    .sorted(Comparator.comparingInt(PaymentAttemptEntity::getAttemptNumber))
                    .toList();
        });
        when(repo.saveAndFlush(any())).thenAnswer(inv -> {
            PaymentAttemptEntity e = inv.getArgument(0);
            attempts.put(e.getId(), e);
            return e;
        });
        return repo;
    }

    private DunningRecordJpaRepository mockDunningRepository() {
        DunningRecordJpaRepository repo = mock(DunningRecordJpaRepository.class);
        when(repo.findByIdAndOrganizationId(any(), any())).thenAnswer(inv -> {
            UUID did = inv.getArgument(0);
            UUID oid = inv.getArgument(1);
            return Optional.ofNullable(dunnings.get(did)).filter(d -> d.getOrganizationId().equals(oid));
        });
        when(repo.findForUpdateByIdAndOrganizationId(any(), any())).thenAnswer(inv -> {
            UUID did = inv.getArgument(0);
            UUID oid = inv.getArgument(1);
            return Optional.ofNullable(dunnings.get(did)).filter(d -> d.getOrganizationId().equals(oid));
        });
        when(repo.findOpenForUpdateByInvoice(any(), any())).thenAnswer(inv -> {
            UUID oid = inv.getArgument(0);
            UUID iid = inv.getArgument(1);
            return dunnings.values().stream()
                    .filter(d -> d.getOrganizationId().equals(oid)
                            && d.getInvoiceId().equals(iid)
                            && d.getState().isUnresolved())
                    .findFirst();
        });
        when(repo.findFirstByOrganizationIdAndInvoiceIdOrderByCreatedAtDesc(any(), any())).thenAnswer(inv -> {
            UUID oid = inv.getArgument(0);
            UUID iid = inv.getArgument(1);
            return dunnings.values().stream()
                    .filter(d -> d.getOrganizationId().equals(oid) && d.getInvoiceId().equals(iid))
                    .findFirst();
        });
        when(repo.findOpenByCustomer(any(), any())).thenAnswer(inv -> {
            UUID oid = inv.getArgument(0);
            UUID cid = inv.getArgument(1);
            return dunnings.values().stream()
                    .filter(d -> d.getOrganizationId().equals(oid)
                            && d.getCustomerId().equals(cid)
                            && d.getState().isUnresolved())
                    .toList();
        });
        when(repo.searchDunning(any(), any(), any(), any(), any())).thenAnswer(inv -> {
            UUID oid = inv.getArgument(0);
            UUID cid = inv.getArgument(1);
            UUID iid = inv.getArgument(2);
            DunningState st = inv.getArgument(3);
            List<DunningRecordEntity> filtered = dunnings.values().stream()
                    .filter(d -> d.getOrganizationId().equals(oid))
                    .filter(d -> cid == null || d.getCustomerId().equals(cid))
                    .filter(d -> iid == null || d.getInvoiceId().equals(iid))
                    .filter(d -> st == null || d.getState() == st)
                    .toList();
            return new org.springframework.data.domain.PageImpl<>(filtered);
        });
        when(repo.saveAndFlush(any())).thenAnswer(inv -> {
            DunningRecordEntity e = inv.getArgument(0);
            dunnings.put(e.getId(), e);
            return e;
        });
        return repo;
    }

    private PaymentRetryJpaRepository mockRetryRepository() {
        PaymentRetryJpaRepository repo = mock(PaymentRetryJpaRepository.class);
        when(repo.findByDunningRecordIdOrderByRetryDayOffsetAsc(any())).thenAnswer(inv -> {
            UUID did = inv.getArgument(0);
            return retries.values().stream()
                    .filter(r -> r.getDunningRecordId().equals(did))
                    .sorted(Comparator.comparingInt(PaymentRetryEntity::getRetryDayOffset))
                    .toList();
        });
        when(repo.findByDunningRecordIdAndStatusOrderByRetryDayOffsetAsc(any(), any())).thenAnswer(inv -> {
            UUID did = inv.getArgument(0);
            PaymentRetryStatus st = inv.getArgument(1);
            return retries.values().stream()
                    .filter(r -> r.getDunningRecordId().equals(did) && r.getStatus() == st)
                    .sorted(Comparator.comparingInt(PaymentRetryEntity::getRetryDayOffset))
                    .toList();
        });
        when(repo.findDueScheduledRetryIds(any(), anyInt())).thenAnswer(inv -> {
            Instant now = inv.getArgument(0);
            int limit = inv.getArgument(1);
            return retries.values().stream()
                    .filter(r -> r.getStatus() == PaymentRetryStatus.SCHEDULED && !r.getScheduledAt().isAfter(now))
                    .sorted(Comparator.comparing(PaymentRetryEntity::getScheduledAt)
                            .thenComparingInt(PaymentRetryEntity::getRetryDayOffset))
                    .limit(limit)
                    .map(PaymentRetryEntity::getId)
                    .toList();
        });
        when(repo.claimDueRetryById(any(), any())).thenAnswer(inv -> {
            UUID id = inv.getArgument(0);
            Instant now = inv.getArgument(1);
            PaymentRetryEntity r = retries.get(id);
            if (r != null && r.getStatus() == PaymentRetryStatus.SCHEDULED && !r.getScheduledAt().isAfter(now)) {
                return Optional.of(r);
            }
            return Optional.empty();
        });
        when(repo.findForUpdateByIdAndOrganizationId(any(), any())).thenAnswer(inv -> {
            UUID id = inv.getArgument(0);
            UUID oid = inv.getArgument(1);
            return Optional.ofNullable(retries.get(id)).filter(r -> r.getOrganizationId().equals(oid));
        });
        when(repo.saveAndFlush(any())).thenAnswer(inv -> {
            PaymentRetryEntity e = inv.getArgument(0);
            retries.put(e.getId(), e);
            return e;
        });
        return repo;
    }

    private DunningHistoryJpaRepository mockDunningHistoryRepository() {
        DunningHistoryJpaRepository repo = mock(DunningHistoryJpaRepository.class);
        when(repo.findByDunningRecordIdOrderByCreatedAtDescIdDesc(any())).thenAnswer(inv -> {
            UUID did = inv.getArgument(0);
            return dunningHistory.stream()
                    .filter(h -> h.getDunningRecordId().equals(did))
                    .sorted(Comparator.comparing(DunningHistoryEntity::getCreatedAt).reversed())
                    .toList();
        });
        when(repo.saveAndFlush(any())).thenAnswer(inv -> {
            DunningHistoryEntity e = inv.getArgument(0);
            dunningHistory.add(e);
            return e;
        });
        return repo;
    }
}
