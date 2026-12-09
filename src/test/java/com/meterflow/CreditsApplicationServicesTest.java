package com.meterflow;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.PlanCatalogueQueryApi;
import com.meterflow.catalogue.api.PricingCalculationLineResponse;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingEngineApi;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.credits.api.AdjustCreditBalanceRequest;
import com.meterflow.credits.api.ApplyCreditToInvoiceRequest;
import com.meterflow.credits.api.ApproveCreditNoteRequest;
import com.meterflow.credits.api.CorrectionRequestStatus;
import com.meterflow.credits.api.CreateCorrectionRequest;
import com.meterflow.credits.api.CreateCreditGrantRequest;
import com.meterflow.credits.api.CreateCreditNoteRequest;
import com.meterflow.credits.api.CreateDisputeRequest;
import com.meterflow.credits.api.CreateRefundRecordRequest;
import com.meterflow.credits.api.CreditAdjustmentDirection;
import com.meterflow.credits.api.CreditApplicationStatus;
import com.meterflow.credits.api.CreditGrantCategory;
import com.meterflow.credits.api.CreditGrantSourceType;
import com.meterflow.credits.api.CreditGrantStatus;
import com.meterflow.credits.api.CreditLedgerTransactionType;
import com.meterflow.credits.api.CreditNoteLineRequest;
import com.meterflow.credits.api.CreditNoteSettlementType;
import com.meterflow.credits.api.CreditNoteStatus;
import com.meterflow.credits.api.DisputeCategory;
import com.meterflow.credits.api.DisputeStatus;
import com.meterflow.credits.api.EvaluateLateEventAdjustmentRequest;
import com.meterflow.credits.api.LateEventAdjustmentDirection;
import com.meterflow.credits.api.LateEventAdjustmentStatus;
import com.meterflow.credits.api.RefundRecordStatus;
import com.meterflow.credits.api.ResolveDisputeRequest;
import com.meterflow.credits.api.RespondDisputeRequest;
import com.meterflow.credits.api.ReverseCreditOperationRequest;
import com.meterflow.credits.api.ReviewDisputeRequest;
import com.meterflow.credits.api.SettleLateEventAdjustmentRequest;
import com.meterflow.credits.application.CreditAccountAndGrantService;
import com.meterflow.credits.application.CreditApplicationService;
import com.meterflow.credits.application.CreditExpirationService;
import com.meterflow.credits.application.CreditMetrics;
import com.meterflow.credits.application.CreditNoteService;
import com.meterflow.credits.application.CreditReversalAndRefundService;
import com.meterflow.credits.application.CreditsOrganizationContextResolver;
import com.meterflow.credits.application.DisputeAndCorrectionService;
import com.meterflow.credits.application.LateEventAdjustmentService;
import com.meterflow.credits.application.MeterFlowCreditsProperties;
import com.meterflow.credits.application.SingleGrantExpirationExecutor;
import com.meterflow.credits.domain.CreditAccountStateMachine;
import com.meterflow.credits.domain.CreditLedgerCalculator;
import com.meterflow.credits.domain.CreditNoteCalculator;
import com.meterflow.credits.domain.CreditNoteNumber;
import com.meterflow.credits.domain.CreditNoteStateMachine;
import com.meterflow.credits.domain.CreditsErrorCode;
import com.meterflow.credits.domain.CreditsException;
import com.meterflow.credits.domain.DisputeStateMachine;
import com.meterflow.credits.domain.FefoGrantAllocator;
import com.meterflow.credits.domain.LateEventDeltaCalculator;
import com.meterflow.credits.infrastructure.persistence.CorrectionApprovalJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CorrectionRequestEntity;
import com.meterflow.credits.infrastructure.persistence.CorrectionRequestJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditAccountEntity;
import com.meterflow.credits.infrastructure.persistence.CreditAccountJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditApplicationAllocationEntity;
import com.meterflow.credits.infrastructure.persistence.CreditApplicationAllocationJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditApplicationEntity;
import com.meterflow.credits.infrastructure.persistence.CreditApplicationJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditExpirationJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditGrantEntity;
import com.meterflow.credits.infrastructure.persistence.CreditGrantJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditLedgerEntryEntity;
import com.meterflow.credits.infrastructure.persistence.CreditLedgerEntryJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditNoteEntity;
import com.meterflow.credits.infrastructure.persistence.CreditNoteJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditNoteLineEntity;
import com.meterflow.credits.infrastructure.persistence.CreditNoteLineJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditReversalJpaRepository;
import com.meterflow.credits.infrastructure.persistence.DisputeEntity;
import com.meterflow.credits.infrastructure.persistence.DisputeHistoryJpaRepository;
import com.meterflow.credits.infrastructure.persistence.DisputeJpaRepository;
import com.meterflow.credits.infrastructure.persistence.InvoiceCreditSummaryEntity;
import com.meterflow.credits.infrastructure.persistence.InvoiceCreditSummaryJpaRepository;
import com.meterflow.credits.infrastructure.persistence.JdbcCreditNoteNumberAllocator;
import com.meterflow.credits.infrastructure.persistence.JdbcCreditsLockHelper;
import com.meterflow.credits.infrastructure.persistence.LateEventAdjustmentEntity;
import com.meterflow.credits.infrastructure.persistence.LateEventAdjustmentJpaRepository;
import com.meterflow.credits.infrastructure.persistence.RefundRecordJpaRepository;
import com.meterflow.customer.api.OrganizationAccessApi;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.invoicing.api.InvoiceLineResponse;
import com.meterflow.invoicing.api.InvoiceLineType;
import com.meterflow.invoicing.api.InvoiceQueryApi;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.invoicing.api.InvoiceTaxLineResponse;
import com.meterflow.invoicing.api.InvoiceTraceResponse;
import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.invoicing.api.TaxCategoryScope;
import com.meterflow.invoicing.api.TaxType;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.MetricCatalogueApi;
import com.meterflow.metering.api.UsageAggregationQueryApi;
import com.meterflow.metering.api.UsageAggregationResponse;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CommandIdempotencyApi;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.domain.CurrencyCode;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Comprehensive unit/service tests verifying Phase 8 grants, funding confirmation, FEFO expiration,
 * invoice credit application, credit note workflows & settlement modes, disputes & corrections,
 * reversals & refund records, and late-event adjustments with historical pricing versions.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CreditsApplicationServicesTest {

    @Mock private CreditAccountJpaRepository accountRepository;
    @Mock private CreditGrantJpaRepository grantRepository;
    @Mock private CreditLedgerEntryJpaRepository ledgerRepository;
    @Mock private CreditExpirationJpaRepository expirationRepository;
    @Mock private InvoiceCreditSummaryJpaRepository summaryRepository;
    @Mock private CreditApplicationJpaRepository applicationRepository;
    @Mock private CreditApplicationAllocationJpaRepository allocationRepository;
    @Mock private CreditNoteJpaRepository creditNoteRepository;
    @Mock private CreditNoteLineJpaRepository creditNoteLineRepository;
    @Mock private DisputeJpaRepository disputeRepository;
    @Mock private DisputeHistoryJpaRepository disputeHistoryRepository;
    @Mock private CorrectionRequestJpaRepository correctionRepository;
    @Mock private CorrectionApprovalJpaRepository approvalRepository;
    @Mock private CreditReversalJpaRepository reversalRepository;
    @Mock private RefundRecordJpaRepository refundRepository;
    @Mock private LateEventAdjustmentJpaRepository lateAdjustmentRepository;

    @Mock private JdbcCreditsLockHelper lockHelper;
    @Mock private JdbcCreditNoteNumberAllocator numberAllocator;
    @Mock private InvoiceQueryApi invoiceQueryApi;
    @Mock private PlanCatalogueQueryApi planCatalogueQueryApi;
    @Mock private PricingEngineApi pricingEngineApi;
    @Mock private UsageAggregationQueryApi aggregationQueryApi;
    @Mock private MetricCatalogueApi metricCatalogueApi;
    @Mock private CurrentActorAccessor currentActorAccessor;
    @Mock private OrganizationAccessApi organizationAccessApi;
    @Mock private CommandIdempotencyApi commandIdempotencyApi;
    @Mock private AuditRecorder auditRecorder;
    @Mock private OutboxWriter outboxWriter;
    @Mock private ApplicationEventPublisher eventPublisher;

    private final Instant fixedNow = Instant.parse("2026-05-01T12:00:00Z");
    private final ClockProvider clockProvider = () -> fixedNow;
    private final MeterFlowCreditsProperties properties = new MeterFlowCreditsProperties(
            false, 5000L, 50, false, "CN", Duration.ofDays(30));

    private UUID orgId;
    private UUID userId;
    private UUID customerId;

    private SingleGrantExpirationExecutor expirationExecutor;
    private CreditExpirationService expirationService;
    private CreditAccountAndGrantService accountAndGrantService;
    private CreditApplicationService applicationService;
    private CreditNoteService creditNoteService;
    private DisputeAndCorrectionService disputeAndCorrectionService;
    private CreditReversalAndRefundService reversalAndRefundService;
    private LateEventAdjustmentService lateEventAdjustmentService;

    @BeforeEach
    void setUp() {
        orgId = UUID.randomUUID();
        userId = UUID.randomUUID();
        customerId = UUID.randomUUID();

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        CreditMetrics metrics = new CreditMetrics(meterRegistry);
        CreditsOrganizationContextResolver resolver = new CreditsOrganizationContextResolver(
                currentActorAccessor, organizationAccessApi);

        lenient().when(currentActorAccessor.getRequiredActor())
                .thenReturn(new AuthenticatedActor(userId, "billing@acme.io", PlatformRole.USER));
        lenient().when(organizationAccessApi.findActiveOrganizationIds(userId)).thenReturn(List.of(orgId));
        lenient().when(organizationAccessApi.requirePermission(any(), any())).thenReturn(OrganizationRole.BILLING_ADMIN);
        lenient().when(commandIdempotencyApi.execute(anyString(), any(), any(), any(), anyInt(), any(), any(), any()))
                .thenAnswer(inv -> {
                    Supplier<?> supplier = inv.getArgument(7);
                    return new CommandIdempotencyApi.IdempotentExecution<>(supplier.get(), false, inv.getArgument(4));
                });

        lenient().when(accountRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(grantRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(grantRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(ledgerRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(ledgerRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(summaryRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(applicationRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(allocationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(creditNoteRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(creditNoteLineRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(disputeRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(disputeHistoryRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(correctionRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(approvalRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(reversalRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(refundRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(lateAdjustmentRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        CreditLedgerCalculator ledgerCalculator = new CreditLedgerCalculator();
        CreditAccountStateMachine accountStateMachine = new CreditAccountStateMachine();
        FefoGrantAllocator fefoAllocator = new FefoGrantAllocator();
        CreditNoteStateMachine cnStateMachine = new CreditNoteStateMachine();
        CreditNoteCalculator cnCalculator = new CreditNoteCalculator();
        DisputeStateMachine disputeStateMachine = new DisputeStateMachine();
        LateEventDeltaCalculator lateDeltaCalculator = new LateEventDeltaCalculator();

        expirationExecutor = new SingleGrantExpirationExecutor(
                grantRepository, accountRepository, ledgerRepository, expirationRepository,
                ledgerCalculator, eventPublisher, outboxWriter, clockProvider, metrics);
        expirationService = new CreditExpirationService(
                grantRepository, expirationExecutor, resolver, properties, clockProvider);
        accountAndGrantService = new CreditAccountAndGrantService(
                accountRepository, grantRepository, ledgerRepository, lockHelper, accountStateMachine,
                ledgerCalculator, fefoAllocator, expirationExecutor, resolver, commandIdempotencyApi,
                auditRecorder, outboxWriter, eventPublisher, clockProvider, metrics, properties);
        applicationService = new CreditApplicationService(
                invoiceQueryApi, accountRepository, grantRepository, ledgerRepository, summaryRepository,
                applicationRepository, allocationRepository, creditNoteRepository, creditNoteLineRepository,
                lockHelper, accountStateMachine, ledgerCalculator, fefoAllocator, expirationExecutor,
                resolver, commandIdempotencyApi, auditRecorder, outboxWriter, eventPublisher,
                clockProvider, metrics, properties);
        creditNoteService = new CreditNoteService(
                invoiceQueryApi, creditNoteRepository, creditNoteLineRepository, summaryRepository,
                accountRepository, grantRepository, ledgerRepository, accountAndGrantService,
                lockHelper, numberAllocator, cnCalculator, cnStateMachine, accountStateMachine,
                resolver, commandIdempotencyApi, auditRecorder, outboxWriter, eventPublisher,
                clockProvider, metrics, properties);
        disputeAndCorrectionService = new DisputeAndCorrectionService(
                invoiceQueryApi, disputeRepository, disputeHistoryRepository, correctionRepository,
                approvalRepository, summaryRepository, creditNoteRepository, creditNoteService,
                lockHelper, cnCalculator, disputeStateMachine, resolver, commandIdempotencyApi,
                auditRecorder, outboxWriter, eventPublisher, clockProvider, metrics, properties);
        reversalAndRefundService = new CreditReversalAndRefundService(
                accountRepository, grantRepository, applicationRepository, allocationRepository,
                creditNoteRepository, summaryRepository, ledgerRepository, reversalRepository,
                refundRepository, accountStateMachine, cnStateMachine, ledgerCalculator, resolver,
                commandIdempotencyApi, auditRecorder, outboxWriter, eventPublisher, clockProvider,
                metrics, properties);
        lateEventAdjustmentService = new LateEventAdjustmentService(
                invoiceQueryApi, planCatalogueQueryApi, pricingEngineApi, aggregationQueryApi,
                metricCatalogueApi, lateAdjustmentRepository, creditNoteService, lateDeltaCalculator,
                resolver, commandIdempotencyApi, auditRecorder, outboxWriter, eventPublisher,
                clockProvider, metrics, properties);
    }

    @Test
    void handlesGrantsFundingConfirmationAdjustmentsExpirationFefoApplicationAndReversals() throws Exception {
        // 1. Unconfirmed PURCHASED credit rejected
        assertThatThrownBy(() -> accountAndGrantService.grantOrFundCredit(
                orgId.toString(), customerId, "k-unverified",
                new CreateCreditGrantRequest(CurrencyCode.BDT, new BigDecimal("500.00"),
                        CreditGrantCategory.PURCHASED, "Prepaid purchase", null, "PSP-1", false, null),
                "127.0.0.1"))
                .isInstanceOf(CreditsException.class)
                .hasFieldOrPropertyWithValue("errorCode", CreditsErrorCode.UNVERIFIED_FUNDING_SOURCE);

        // 2. Confirmed purchase succeeds on new BDT account
        CreditAccountEntity account = new CreditAccountEntity(UUID.randomUUID(), orgId, customerId, CurrencyCode.BDT, fixedNow);
        when(accountRepository.findByOrganizationIdAndCustomerIdAndCurrency(orgId, customerId, CurrencyCode.BDT))
                .thenReturn(Optional.of(account));
        when(accountRepository.findByOrgAndCustomerAndCurrencyForUpdate(orgId, customerId, CurrencyCode.BDT))
                .thenReturn(Optional.of(account));

        var purchased = accountAndGrantService.grantOrFundCredit(
                orgId.toString(), customerId, "k-pur-1",
                new CreateCreditGrantRequest(CurrencyCode.BDT, new BigDecimal("500.00"),
                        CreditGrantCategory.PURCHASED, "Confirmed topup", null, "EXT-BANK-88", true, null),
                "127.0.0.1");
        assertThat(purchased.sourceType()).isEqualTo(CreditGrantSourceType.PURCHASED_FUNDING);
        assertThat(account.getAvailableBalanceAmount()).isEqualByComparingTo("500.00");

        // 3. Inline expiration excludes expired grants while spending expiringSoon grant first (FEFO)
        UUID invoiceId = UUID.randomUUID();
        InvoiceResponse invoice = new InvoiceResponse(
                invoiceId, "INV-2026-000010", orgId, customerId, UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                CurrencyCode.BDT, InvoiceStatus.FINALIZED, fixedNow.minusSeconds(86400), fixedNow,
                fixedNow, fixedNow.plusSeconds(86400), new BigDecimal("1000.00"), BigDecimal.ZERO,
                new BigDecimal("150.00"), new BigDecimal("1150.00"), "HALF_EVEN", fixedNow, 1L, fixedNow, fixedNow
        );
        when(invoiceQueryApi.findInvoice(orgId, invoiceId)).thenReturn(Optional.of(invoice));
        InvoiceCreditSummaryEntity summary = buildSummary(invoice);
        when(summaryRepository.findByInvoiceIdAndOrganizationIdForUpdate(invoiceId, orgId)).thenReturn(Optional.of(summary));

        CreditGrantEntity expiredGrant = new CreditGrantEntity(
                UUID.randomUUID(), orgId, customerId, account.getId(), CreditGrantSourceType.GRANT,
                CreditGrantCategory.PROMOTIONAL, CurrencyCode.BDT, new BigDecimal("200.00"),
                fixedNow.minusSeconds(10), null, false, null, "Expired promo", userId, "admin", null, fixedNow.minusSeconds(3600));
        CreditGrantEntity soonGrant = new CreditGrantEntity(
                UUID.randomUUID(), orgId, customerId, account.getId(), CreditGrantSourceType.GRANT,
                CreditGrantCategory.PROMOTIONAL, CurrencyCode.BDT, new BigDecimal("300.00"),
                fixedNow.plusSeconds(3600), null, false, null, "Soon promo", userId, "admin", null, fixedNow.minusSeconds(100));
        CreditGrantEntity nonExpiringGrant = new CreditGrantEntity(
                purchased.id(), orgId, customerId, account.getId(), CreditGrantSourceType.PURCHASED_FUNDING,
                CreditGrantCategory.PURCHASED, CurrencyCode.BDT, new BigDecimal("500.00"),
                null, "EXT-BANK-88", true, null, "Confirmed topup", userId, "admin", null, fixedNow);
        account.applyGrant(new BigDecimal("500.00"), fixedNow); // reflect 200 expired + 300 soon in projection (total 1000.00)

        when(accountRepository.findByIdAndOrganizationIdForUpdate(account.getId(), orgId)).thenReturn(Optional.of(account));
        when(grantRepository.findActiveGrantsForFefoUpdate(account.getId()))
                .thenReturn(List.of(expiredGrant, soonGrant, nonExpiringGrant))
                .thenReturn(List.of(soonGrant, nonExpiringGrant));
        when(expirationRepository.existsByCreditGrantId(expiredGrant.getId())).thenReturn(false);

        var applied = applicationService.applyCreditToInvoice(
                orgId.toString(), invoiceId, "app-k1",
                new ApplyCreditToInvoiceRequest(new BigDecimal("450.00"), "Partial FEFO payment"), "127.0.0.1");

        assertThat(applied.appliedAmount()).isEqualByComparingTo("450.00");
        assertThat(applied.remainingInvoiceOutstanding()).isEqualByComparingTo("700.00"); // 1150 - 450
        assertThat(expiredGrant.getStatus()).isEqualTo(CreditGrantStatus.EXPIRED);
        assertThat(soonGrant.getRemainingAmount()).isEqualByComparingTo("0.00"); // exhausted first (FEFO)
        assertThat(soonGrant.getStatus()).isEqualTo(CreditGrantStatus.DEPLETED);
        assertThat(nonExpiringGrant.getRemainingAmount()).isEqualByComparingTo("350.00"); // 500 - 150 remaining after FEFO
        assertThat(account.getAvailableBalanceAmount()).isEqualByComparingTo("350.00"); // 1000 - 200 expired - 450 applied

        // Reconcile projected balance vs full ledger stream
        when(ledgerRepository.findByCreditAccountIdOrderByCreatedAtAscIdAsc(account.getId()))
                .thenReturn(List.of(
                        ledgerRow(account, CreditLedgerTransactionType.CREDIT_PURCHASED, "500.00", "500.00"),
                        ledgerRow(account, CreditLedgerTransactionType.CREDIT_GRANTED, "500.00", "500.00"),
                        ledgerRow(account, CreditLedgerTransactionType.CREDIT_EXPIRED, "200.00", "-200.00"),
                        ledgerRow(account, CreditLedgerTransactionType.CREDIT_APPLIED, "450.00", "-450.00")
                ));
        var rec = accountAndGrantService.reconcileAccount(orgId.toString(), customerId, CurrencyCode.BDT);
        assertThat(rec.reconciledMatch()).isTrue();
        assertThat(rec.ledgerAvailableBalance()).isEqualByComparingTo("350.00");

        // 4. Reversing application restores grant balances & invoice outstanding
        CreditApplicationEntity appEntity = new CreditApplicationEntity(
                applied.id(), orgId, customerId, account.getId(), invoiceId, CurrencyCode.BDT,
                new BigDecimal("450.00"), applied.ledgerEntryId(), "app-k1", "Partial FEFO",
                userId, "billing@acme.io", fixedNow, fixedNow);
        when(applicationRepository.findById(applied.id())).thenReturn(Optional.of(appEntity));
        when(applicationRepository.findByIdAndOrganizationIdForUpdate(applied.id(), orgId)).thenReturn(Optional.of(appEntity));
        CreditApplicationAllocationEntity s1 = new CreditApplicationAllocationEntity(
                UUID.randomUUID(), applied.id(), soonGrant.getId(), new BigDecimal("300.00"), CurrencyCode.BDT, fixedNow);
        CreditApplicationAllocationEntity s2 = new CreditApplicationAllocationEntity(
                UUID.randomUUID(), applied.id(), nonExpiringGrant.getId(), new BigDecimal("150.00"), CurrencyCode.BDT, fixedNow);
        when(allocationRepository.findByCreditApplicationIdForUpdate(applied.id())).thenReturn(List.of(s1, s2));
        when(grantRepository.findByIdAndOrganizationIdForUpdate(soonGrant.getId(), orgId)).thenReturn(Optional.of(soonGrant));
        when(grantRepository.findByIdAndOrganizationIdForUpdate(nonExpiringGrant.getId(), orgId)).thenReturn(Optional.of(nonExpiringGrant));

        var rev = reversalAndRefundService.reverseApplication(
                orgId.toString(), applied.id(), "rev-k1",
                new ReverseCreditOperationRequest(new BigDecimal("450.00"), "Reverse application"), "127.0.0.1");
        assertThat(rev.reversalAmount()).isEqualByComparingTo("450.00");
        assertThat(appEntity.getStatus()).isEqualTo(CreditApplicationStatus.REVERSED);
        assertThat(account.getAvailableBalanceAmount()).isEqualByComparingTo("800.00");
        assertThat(summary.remainingOutstandingAmount()).isEqualByComparingTo("1150.00");
    }

    @Test
    void handlesDisputesCorrectionApprovalCreditNotesSettlementModesAndRefunds() throws Exception {
        UUID invoiceId = UUID.randomUUID();
        UUID lineId = UUID.randomUUID();
        InvoiceResponse invoice = new InvoiceResponse(
                invoiceId, "INV-2026-000022", orgId, customerId, UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                CurrencyCode.USD, InvoiceStatus.FINALIZED, fixedNow.minusSeconds(86400), fixedNow,
                fixedNow, fixedNow.plusSeconds(86400), new BigDecimal("1000.00"), BigDecimal.ZERO,
                new BigDecimal("100.00"), new BigDecimal("1100.00"), "HALF_EVEN", fixedNow, 1L, fixedNow, fixedNow
        );
        InvoiceTraceResponse trace = new InvoiceTraceResponse(
                invoice,
                List.of(new InvoiceLineResponse(
                        lineId, invoiceId, 1, InvoiceLineType.USAGE_CHARGE, "Tokens", UUID.randomUUID(), "TOKENS",
                        UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1L,
                        null, new BigDecimal("1000"), BigDecimal.ZERO, new BigDecimal("1000"), new BigDecimal("1.00"),
                        new BigDecimal("1000.00"), true, BigDecimal.ZERO, new BigDecimal("1000.00"), CurrencyCode.USD, Map.of()
                )),
                List.of(new InvoiceTaxLineResponse(
                        UUID.randomUUID(), UUID.randomUUID(), "US_TAX", "Sales Tax", TaxType.SALES_TAX,
                        new BigDecimal("10.0000"), TaxCalculationMode.EXCLUSIVE, TaxCategoryScope.ALL,
                        new BigDecimal("1000.00"), new BigDecimal("100.00"), CurrencyCode.USD, fixedNow
                )),
                null, Map.of()
        );
        when(invoiceQueryApi.findInvoice(orgId, invoiceId)).thenReturn(Optional.of(invoice));
        when(invoiceQueryApi.findInvoiceTrace(orgId, invoiceId)).thenReturn(Optional.of(trace));

        InvoiceCreditSummaryEntity summary = buildSummary(invoice);
        when(summaryRepository.findByInvoiceIdAndOrganizationIdForUpdate(invoiceId, orgId)).thenReturn(Optional.of(summary));
        when(creditNoteRepository.sumUnfinalizedReservedSubtotalByInvoice(invoiceId)).thenReturn(BigDecimal.ZERO);
        when(creditNoteRepository.sumUnfinalizedReservedTaxByInvoice(invoiceId)).thenReturn(BigDecimal.ZERO);
        when(creditNoteRepository.sumUnfinalizedReservedTotalByInvoice(invoiceId)).thenReturn(BigDecimal.ZERO);

        CreditAccountEntity usdAccount = new CreditAccountEntity(UUID.randomUUID(), orgId, customerId, CurrencyCode.USD, fixedNow);
        when(accountRepository.findByOrganizationIdAndCustomerIdAndCurrency(orgId, customerId, CurrencyCode.USD))
                .thenReturn(Optional.of(usdAccount));
        when(accountRepository.findByOrgAndCustomerAndCurrencyForUpdate(orgId, customerId, CurrencyCode.USD))
                .thenReturn(Optional.of(usdAccount));

        // Dispute lifecycle: OPEN -> UNDER_REVIEW -> NEEDS_INFORMATION -> UNDER_REVIEW -> RESOLVED -> CLOSED
        var opened = disputeAndCorrectionService.openDispute(orgId.toString(), invoiceId, "d-k1",
                new CreateDisputeRequest(lineId, DisputeCategory.INCORRECT_PRICING, "Double-counted tier"), "127.0.0.1");
        DisputeEntity dEntity = new DisputeEntity(
                opened.id(), orgId, customerId, invoiceId, lineId, DisputeCategory.INCORRECT_PRICING,
                "Double-counted tier", userId, "billing@acme.io", "d-k1", fixedNow);
        when(disputeRepository.findByIdAndOrganizationId(opened.id(), orgId)).thenReturn(Optional.of(dEntity));
        when(disputeRepository.findByIdAndOrganizationIdForUpdate(opened.id(), orgId)).thenReturn(Optional.of(dEntity));

        assertThat(disputeAndCorrectionService.reviewDispute(orgId.toString(), opened.id(),
                new ReviewDisputeRequest(userId, "billing@acme.io", "Inspecting"), "127.0.0.1").status())
                .isEqualTo(DisputeStatus.UNDER_REVIEW);
        assertThat(disputeAndCorrectionService.requestInfoOnDispute(orgId.toString(), opened.id(),
                new RespondDisputeRequest("Please upload trace log")).status())
                .isEqualTo(DisputeStatus.NEEDS_INFORMATION);
        assertThat(disputeAndCorrectionService.respondToDispute(orgId.toString(), opened.id(),
                new RespondDisputeRequest("Uploaded trace #9")).status())
                .isEqualTo(DisputeStatus.UNDER_REVIEW);
        assertThat(disputeAndCorrectionService.resolveDispute(orgId.toString(), opened.id(),
                new ResolveDisputeRequest("Confirmed 200 USD overbill"), "127.0.0.1").status())
                .isEqualTo(DisputeStatus.RESOLVED);
        assertThat(disputeAndCorrectionService.closeDispute(orgId.toString(), opened.id()).status())
                .isEqualTo(DisputeStatus.CLOSED);

        // Correction request with duplicate active scope prevention + approve -> execute
        when(correctionRepository.existsActiveForInvoiceScope(invoiceId, lineId.toString()))
                .thenReturn(false).thenReturn(true);
        var corr = disputeAndCorrectionService.createCorrectionRequest(orgId.toString(), "c-k1",
                new CreateCorrectionRequest(invoiceId, opened.id(), List.of(lineId),
                        CreditNoteSettlementType.REDUCE_INVOICE_RECEIVABLE,
                        new BigDecimal("200.00"), null, true, "Adjust line charge", Map.of()), "127.0.0.1");
        assertThat(corr.proposedSubtotalAmount()).isEqualByComparingTo("200.00");
        assertThat(corr.proposedTaxAmount()).isEqualByComparingTo("20.00");
        assertThat(corr.proposedTotalAmount()).isEqualByComparingTo("220.00");

        // Second active correction on same line fails DUPLICATE_ACTIVE_CORRECTION
        assertThatThrownBy(() -> disputeAndCorrectionService.createCorrectionRequest(orgId.toString(), "c-k2",
                new CreateCorrectionRequest(invoiceId, opened.id(), List.of(lineId),
                        CreditNoteSettlementType.REDUCE_INVOICE_RECEIVABLE,
                        new BigDecimal("50.00"), null, true, "Duplicate request", Map.of()), "127.0.0.1"))
                .isInstanceOf(CreditsException.class)
                .hasFieldOrPropertyWithValue("errorCode", CreditsErrorCode.DUPLICATE_ACTIVE_CORRECTION);

        CorrectionRequestEntity corrEntity = new CorrectionRequestEntity(
                corr.id(), orgId, customerId, invoiceId, opened.id(), List.of(lineId), lineId.toString(),
                CurrencyCode.USD, CreditNoteSettlementType.REDUCE_INVOICE_RECEIVABLE,
                new BigDecimal("200.00"), new BigDecimal("20.00"), new BigDecimal("220.00"),
                "Adjust line charge", Map.of(), userId, "billing@acme.io", "c-k1", fixedNow);
        when(correctionRepository.findByIdAndOrganizationIdForUpdate(corr.id(), orgId)).thenReturn(Optional.of(corrEntity));
        when(numberAllocator.allocateNext(orgId, "CN", fixedNow)).thenReturn(CreditNoteNumber.format("CN", 2026, 1));

        disputeAndCorrectionService.approveCorrectionRequest(
                orgId.toString(), corr.id(), new ApproveCreditNoteRequest("Verified") != null ?
                        new com.meterflow.credits.api.DecisionCorrectionRequest("Verified") : null, "127.0.0.1");

        CreditNoteEntity[] capturedCn = new CreditNoteEntity[1];
        when(creditNoteRepository.saveAndFlush(any())).thenAnswer(i -> {
            capturedCn[0] = i.getArgument(0);
            return capturedCn[0];
        });
        when(creditNoteRepository.findByIdAndOrganizationIdForUpdate(any(), any()))
                .thenAnswer(i -> Optional.of(capturedCn[0]));

        var executed = disputeAndCorrectionService.executeCorrectionRequest(orgId.toString(), corr.id(), "ce-k1", "127.0.0.1");
        assertThat(executed.status()).isEqualTo(CorrectionRequestStatus.EXECUTED);
        assertThat(capturedCn[0].getStatus()).isEqualTo(CreditNoteStatus.FINALIZED);
        assertThat(capturedCn[0].getCreditNoteNumber()).isEqualTo("CN-2026-000001");
        // REDUCE_INVOICE_RECEIVABLE must NOT inflate customer prepaid wallet balance!
        assertThat(usdAccount.getAvailableBalanceAmount()).isEqualByComparingTo("0.00");
        assertThat(summary.remainingOutstandingAmount()).isEqualByComparingTo("880.00"); // 1100 - 220

        // Separate REFUND_ELIGIBLE finalized credit note -> refund record works cleanly without external payment call
        CreditNoteEntity refundCn = new CreditNoteEntity(
                UUID.randomUUID(), orgId, customerId, invoiceId, null, CurrencyCode.USD,
                CreditNoteSettlementType.REFUND_ELIGIBLE, CreditNoteStatus.APPROVED,
                new BigDecimal("100.00"), new BigDecimal("10.00"), new BigDecimal("110.00"),
                "Customer refund note", userId, "billing@acme.io", null, fixedNow);
        refundCn.markFinalized("CN-2026-000002", null, UUID.randomUUID(), fixedNow);
        when(creditNoteRepository.findByIdAndOrganizationId(refundCn.getId(), orgId)).thenReturn(Optional.of(refundCn));
        when(refundRepository.existsByCreditNoteId(refundCn.getId())).thenReturn(false);
        when(reversalRepository.sumReversedAmountForTarget(orgId, com.meterflow.credits.api.CreditReversalTargetType.CREDIT_NOTE, refundCn.getId()))
                .thenReturn(BigDecimal.ZERO);

        var refundRecord = reversalAndRefundService.createRefundRecord(
                orgId.toString(), refundCn.getId(), "ref-k1",
                new CreateRefundRecordRequest("Refund issued to bank outside Phase 8"), "127.0.0.1");
        assertThat(refundRecord.status()).isEqualTo(RefundRecordStatus.RECORDED);
        assertThat(refundRecord.refundAmount()).isEqualByComparingTo("110.00");
    }

    @Test
    void evaluatesAndSettlesLateEventAdjustmentUsingHistoricalPricingVersionAndTax() throws Exception {
        UUID invoiceId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID oldVersionId = UUID.randomUUID();
        UUID compId = UUID.randomUUID();
        UUID aggId = UUID.randomUUID();
        Instant pStart = Instant.parse("2026-04-01T00:00:00Z");
        Instant pEnd = Instant.parse("2026-05-01T00:00:00Z");

        InvoiceResponse invoice = new InvoiceResponse(
                invoiceId, "INV-2026-000099", orgId, customerId, UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), planId, oldVersionId, UUID.randomUUID(),
                CurrencyCode.BDT, InvoiceStatus.FINALIZED, pStart, pEnd, pEnd, pEnd.plusSeconds(86400),
                new BigDecimal("100.00"), BigDecimal.ZERO, new BigDecimal("15.00"), new BigDecimal("115.00"),
                "HALF_EVEN", pEnd, 1L, pEnd, pEnd
        );
        PricingCalculationTraceResponse origTrace = new PricingCalculationTraceResponse(
                invoice.pricingCalculationId(), orgId, customerId, planId, oldVersionId,
                "PRO", "Pro Plan", 1, CurrencyCode.BDT, WindowGranularity.MONTHLY, pStart, pEnd,
                new BigDecimal("100.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100.00"),
                new BigDecimal("100.00"), "HALF_EVEN", pEnd, Map.of(), List.of()
        );
        InvoiceTraceResponse fullTrace = new InvoiceTraceResponse(
                invoice,
                List.of(new InvoiceLineResponse(
                        UUID.randomUUID(), invoiceId, 1, InvoiceLineType.USAGE_CHARGE, "API Calls", metricId, "API",
                        compId, oldVersionId, invoice.pricingCalculationId(), UUID.randomUUID(), aggId, 1L,
                        null, new BigDecimal("100"), BigDecimal.ZERO, new BigDecimal("100"), new BigDecimal("1.00"),
                        new BigDecimal("100.00"), true, BigDecimal.ZERO, new BigDecimal("100.00"), CurrencyCode.BDT, Map.of()
                )),
                List.of(new InvoiceTaxLineResponse(
                        UUID.randomUUID(), UUID.randomUUID(), "BD_VAT", "VAT", TaxType.VAT,
                        new BigDecimal("15.0000"), TaxCalculationMode.EXCLUSIVE, TaxCategoryScope.ALL,
                        new BigDecimal("100.00"), new BigDecimal("15.00"), CurrencyCode.BDT, pEnd
                )),
                origTrace, Map.of()
        );
        PricingPlanVersionResponse oldVersion = new PricingPlanVersionResponse(
                oldVersionId, planId, orgId, "PRO", "Pro Plan", 1, PricingPlanVersionStatus.PUBLISHED,
                BillingCycle.MONTHLY, CurrencyCode.BDT, pStart, pStart, null, null,
                List.of(new PricingComponentResponse(
                        compId, 1, "API", null, BuiltInChargeTypes.PER_UNIT, metricId, "API",
                        false, true, new ChargeConfigurationSpec(CurrencyCode.BDT, null, new BigDecimal("1.00"),
                        null, null, null, null, false, Map.of()), List.of(), null, null
                ))
        );

        when(invoiceQueryApi.findInvoiceTrace(orgId, invoiceId)).thenReturn(Optional.of(fullTrace));
        when(planCatalogueQueryApi.findPlanVersion(orgId, oldVersionId)).thenReturn(Optional.of(oldVersion));
        when(aggregationQueryApi.recomputeWindow(any(), any(), any(), any())).thenReturn(new UsageAggregationResponse(
                aggId, orgId, customerId, metricId, "API", AggregationType.SUM, WindowGranularity.MONTHLY,
                pStart, pEnd, new BigDecimal("250"), null, null, 2L, 2L, 1L, pStart, pEnd, null, null, fixedNow
        ));
        when(pricingEngineApi.calculateAndRecord(any(), any(), any())).thenReturn(new PricingCalculationTraceResponse(
                UUID.randomUUID(), orgId, customerId, planId, oldVersionId,
                "PRO", "Pro Plan", 1, CurrencyCode.BDT, WindowGranularity.MONTHLY, pStart, pEnd,
                new BigDecimal("250.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("250.00"),
                new BigDecimal("250.00"), "HALF_EVEN", fixedNow, Map.of(), List.of()
        ));
        when(lateAdjustmentRepository.findByOriginalInvoiceIdAndAggregationRevisionSignature(any(), any()))
                .thenReturn(Optional.empty());

        var eval = lateEventAdjustmentService.evaluateAdjustment(
                orgId.toString(), "late-k1", new EvaluateLateEventAdjustmentRequest(invoiceId, null), "127.0.0.1");

        // Recomputed = 250 - Orig 100 = +150 subtotal, +15% VAT = +22.50 -> +172.50 DEBIT adjustment
        assertThat(eval.originalPricingPlanVersionId()).isEqualTo(oldVersionId);
        assertThat(eval.adjustmentDirection()).isEqualTo(LateEventAdjustmentDirection.DEBIT);
        assertThat(eval.netSubtotalDelta()).isEqualByComparingTo("150.00");
        assertThat(eval.taxDelta()).isEqualByComparingTo("22.50");
        assertThat(eval.netTotalDelta()).isEqualByComparingTo("172.50");
        assertThat(eval.status()).isEqualTo(LateEventAdjustmentStatus.DETECTED);

        // Settle DEBIT queues cleanly for next billing cycle without altering original finalized invoice
        LateEventAdjustmentEntity adjEntity = new LateEventAdjustmentEntity(
                eval.id(), orgId, customerId, invoice.subscriptionId(), invoice.subscriptionPeriodId(),
                invoiceId, oldVersionId, invoice.pricingCalculationId(), eval.resultingPricingCalculationId(),
                eval.aggregationRevisionSignature(), CurrencyCode.BDT, eval.originalSubtotal(), eval.recalculatedSubtotal(),
                eval.netSubtotalDelta(), eval.taxDelta(), eval.netTotalDelta(), LateEventAdjustmentDirection.DEBIT,
                LateEventAdjustmentStatus.DETECTED, eval.evidencePayload(), fixedNow, "late-k1", fixedNow
        );
        when(lateAdjustmentRepository.findByIdAndOrganizationIdForUpdate(eval.id(), orgId))
                .thenReturn(Optional.of(adjEntity));
        var settled = lateEventAdjustmentService.settleAdjustment(
                orgId.toString(), eval.id(), "settle-k1",
                new SettleLateEventAdjustmentRequest(null, false, "Queue for next invoice"), "127.0.0.1");
        assertThat(settled.status()).isEqualTo(LateEventAdjustmentStatus.QUEUED_FOR_NEXT_INVOICE);
    }

    private InvoiceCreditSummaryEntity buildSummary(InvoiceResponse invoice) throws Exception {
        var ctor = InvoiceCreditSummaryEntity.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        InvoiceCreditSummaryEntity s = ctor.newInstance();
        set(s, "invoiceId", invoice.id());
        set(s, "organizationId", invoice.organizationId());
        set(s, "customerId", invoice.customerId());
        set(s, "currency", invoice.currency());
        set(s, "invoiceSubtotal", invoice.subtotalAmount());
        set(s, "invoiceTaxTotal", invoice.taxTotalAmount());
        set(s, "invoiceGrandTotal", invoice.grandTotalAmount());
        set(s, "appliedCreditTotal", BigDecimal.ZERO);
        set(s, "creditNoteSubtotal", BigDecimal.ZERO);
        set(s, "creditNoteTax", BigDecimal.ZERO);
        set(s, "creditNoteTotal", BigDecimal.ZERO);
        set(s, "receivableReductionCnTotal", BigDecimal.ZERO);
        set(s, "updatedAt", fixedNow);
        return s;
    }

    private CreditLedgerEntryEntity ledgerRow(
            CreditAccountEntity account,
            CreditLedgerTransactionType type,
            String amount,
            String delta
    ) {
        return new CreditLedgerEntryEntity(
                UUID.randomUUID(), account.getOrganizationId(), account.getCustomerId(), account.getId(),
                type, new BigDecimal(amount), new BigDecimal(delta), BigDecimal.ZERO, account.getCurrency(),
                "TEST", UUID.randomUUID(), null, null, type.name(), userId, "billing@acme.io",
                fixedNow, Map.of(), fixedNow
        );
    }

    private void set(Object target, String fieldName, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(fieldName);
        f.setAccessible(true);
        f.set(target, value);
    }
}
