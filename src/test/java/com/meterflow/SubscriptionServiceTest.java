package com.meterflow;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.PlanCatalogueQueryApi;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingPlanResponse;
import com.meterflow.catalogue.api.PricingPlanStatus;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.customer.api.OrganizationAccessApi;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CommandIdempotencyApi;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.CurrencyMismatchException;
import com.meterflow.subscription.api.CancelSubscriptionRequest;
import com.meterflow.subscription.api.CancellationTiming;
import com.meterflow.subscription.api.ChangeTiming;
import com.meterflow.subscription.api.CreateSubscriptionRequest;
import com.meterflow.subscription.api.PauseSubscriptionRequest;
import com.meterflow.subscription.api.SubscriptionChangeRequest;
import com.meterflow.subscription.api.SubscriptionChangeStatus;
import com.meterflow.subscription.api.SubscriptionChangeType;
import com.meterflow.subscription.api.SubscriptionPeriodStatus;
import com.meterflow.subscription.api.SubscriptionResponse;
import com.meterflow.subscription.api.SubscriptionStatus;
import com.meterflow.subscription.api.TrialConfigRequest;
import com.meterflow.subscription.application.MeterFlowSubscriptionProperties;
import com.meterflow.subscription.application.SingleSubscriptionLifecycleExecutor;
import com.meterflow.subscription.application.SubscriptionHistoryRecorder;
import com.meterflow.subscription.application.SubscriptionLifecycleBatchProcessor;
import com.meterflow.subscription.application.SubscriptionManagementService;
import com.meterflow.subscription.application.SubscriptionMetrics;
import com.meterflow.subscription.application.SubscriptionOrganizationContextResolver;
import com.meterflow.subscription.domain.BillingCycleAnchor;
import com.meterflow.subscription.domain.BillingPeriodCalculator;
import com.meterflow.subscription.domain.ProrationCalculator;
import com.meterflow.subscription.domain.SubscriptionErrorCode;
import com.meterflow.subscription.domain.SubscriptionException;
import com.meterflow.subscription.domain.SubscriptionStateMachine;
import com.meterflow.subscription.infrastructure.persistence.ProrationAdjustmentEntity;
import com.meterflow.subscription.infrastructure.persistence.ProrationAdjustmentJpaRepository;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionChangeEntity;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionChangeJpaRepository;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionEntity;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionHistoryJpaRepository;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionJpaRepository;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionPeriodEntity;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionPeriodJpaRepository;
import com.meterflow.subscription.infrastructure.persistence.TrialConfigurationEntity;
import com.meterflow.subscription.infrastructure.persistence.TrialConfigurationJpaRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Service-layer unit tests verifying subscription provisioning, trials, proration changes,
 * scheduled changes, pause/resume, cancellation, and fault-isolated batch scheduling.
 */
class SubscriptionServiceTest {

    private SubscriptionJpaRepository subscriptionRepo;
    private SubscriptionPeriodJpaRepository periodRepo;
    private SubscriptionChangeJpaRepository changeRepo;
    private ProrationAdjustmentJpaRepository prorationRepo;
    private SubscriptionHistoryJpaRepository historyRepo;
    private TrialConfigurationJpaRepository trialConfigRepo;
    private PlanCatalogueQueryApi planQueryApi;
    private SubscriptionHistoryRecorder historyRecorder;
    private ApplicationEventPublisher eventPublisher;
    private AtomicReference<Instant> nowRef;

    private SubscriptionManagementService service;
    private SubscriptionManagementService serviceNoImmediateDowngrade;

    private final UUID orgId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();
    private final UUID starterPlanId = UUID.randomUUID();
    private final UUID starterVerId = UUID.randomUUID();
    private final UUID proPlanId = UUID.randomUUID();
    private final UUID proVerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        subscriptionRepo = mock(SubscriptionJpaRepository.class);
        periodRepo = mock(SubscriptionPeriodJpaRepository.class);
        changeRepo = mock(SubscriptionChangeJpaRepository.class);
        prorationRepo = mock(ProrationAdjustmentJpaRepository.class);
        historyRepo = mock(SubscriptionHistoryJpaRepository.class);
        trialConfigRepo = mock(TrialConfigurationJpaRepository.class);
        planQueryApi = mock(PlanCatalogueQueryApi.class);
        OrganizationAccessApi orgAccessApi = mock(OrganizationAccessApi.class);
        CurrentActorAccessor actorAccessor = mock(CurrentActorAccessor.class);
        AuditRecorder auditRecorder = mock(AuditRecorder.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        nowRef = new AtomicReference<>(Instant.parse("2026-04-01T00:00:00Z"));
        ClockProvider clock = nowRef::get;

        when(actorAccessor.getRequiredActor()).thenReturn(new AuthenticatedActor(userId, "billing@acme.io", PlatformRole.USER));
        when(orgAccessApi.findActiveOrganizationIds(userId)).thenReturn(List.of(orgId));
        when(orgAccessApi.requirePermission(orgId, OrganizationPermission.BILLING_MANAGE)).thenReturn(OrganizationRole.OWNER);
        when(orgAccessApi.requirePermission(orgId, OrganizationPermission.ORG_READ)).thenReturn(OrganizationRole.OWNER);

        historyRecorder = new SubscriptionHistoryRecorder(historyRepo, clock);
        SubscriptionOrganizationContextResolver resolver = new SubscriptionOrganizationContextResolver(actorAccessor, orgAccessApi);

        CommandIdempotencyApi passThroughIdempotency = new CommandIdempotencyApi() {
            @Override
            public <T> IdempotentExecution<T> execute(
                    String scopeType, UUID scopeId, String idempotencyKey, Object canonicalRequestPayload,
                    int successStatus, Class<T> responseType, Duration ttl, Supplier<T> command
            ) {
                return new IdempotentExecution<>(command.get(), false, successStatus);
            }
        };

        SubscriptionMetrics metrics = new SubscriptionMetrics(new SimpleMeterRegistry());
        var defaultProps = new MeterFlowSubscriptionProperties(false, 60_000L, 100, true, Duration.ofDays(30));
        var restrictedDowngradeProps = new MeterFlowSubscriptionProperties(false, 60_000L, 100, false, Duration.ofDays(30));

        service = new SubscriptionManagementService(
                subscriptionRepo, periodRepo, changeRepo, prorationRepo, historyRepo, trialConfigRepo,
                planQueryApi, new SubscriptionStateMachine(), new BillingPeriodCalculator(), new ProrationCalculator(),
                historyRecorder, resolver, passThroughIdempotency, eventPublisher, auditRecorder, clock, metrics, defaultProps);

        serviceNoImmediateDowngrade = new SubscriptionManagementService(
                subscriptionRepo, periodRepo, changeRepo, prorationRepo, historyRepo, trialConfigRepo,
                planQueryApi, new SubscriptionStateMachine(), new BillingPeriodCalculator(), new ProrationCalculator(),
                historyRecorder, resolver, passThroughIdempotency, eventPublisher, auditRecorder, clock, metrics, restrictedDowngradeProps);

        stubPublishedPlan(starterPlanId, starterVerId, "STARTER", CurrencyCode.USD, BillingCycle.MONTHLY, "500.00", "100.00");
        stubPublishedPlan(proPlanId, proVerId, "PRO", CurrencyCode.USD, BillingCycle.MONTHLY, "1500.00", "200.00");
        when(periodRepo.findMaxPeriodIndex(any())).thenReturn(-1);
        when(changeRepo.findBySubscriptionIdAndStatusOrderByCreatedAtAsc(any(), any())).thenReturn(List.of());
    }

    @Test
    void provisionsActiveAndPendingSubscriptionsAndRejectsDraftOrDuplicateOrCurrencyMismatch() {
        var req = new CreateSubscriptionRequest(customerId, starterVerId, 2, null, false, false, null, CurrencyCode.USD);
        SubscriptionResponse active = service.createSubscription(null, "k1", req, "127.0.0.1");

        assertThat(active.status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(active.usageEligible()).isTrue();
        assertThat(active.seatCount()).isEqualTo(2);
        assertThat(active.currentPeriodStart()).isEqualTo(Instant.parse("2026-04-01T00:00:00Z"));
        assertThat(active.currentPeriodEnd()).isEqualTo(Instant.parse("2026-05-01T00:00:00Z"));
        verify(periodRepo).save(any(SubscriptionPeriodEntity.class));

        // Duplicate active subscription for same customer + plan is rejected
        when(subscriptionRepo.existsByOrganizationIdAndCustomerIdAndPricingPlanIdAndStatusIn(
                eq(orgId), eq(customerId), eq(starterPlanId), any())).thenReturn(true);
        assertThatThrownBy(() -> service.createSubscription(null, null, req, "127.0.0.1"))
                .isInstanceOf(SubscriptionException.class)
                .satisfies(e -> assertThat(((SubscriptionException) e).getErrorCode())
                        .isEqualTo(SubscriptionErrorCode.SUBSCRIPTION_ALREADY_EXISTS));
        when(subscriptionRepo.existsByOrganizationIdAndCustomerIdAndPricingPlanIdAndStatusIn(
                eq(orgId), eq(customerId), eq(starterPlanId), any())).thenReturn(false);

        // Currency mismatch throws 422 CurrencyMismatchException
        var bdtMismatch = new CreateSubscriptionRequest(customerId, starterVerId, 1, null, false, false, null, CurrencyCode.BDT);
        assertThatThrownBy(() -> service.createSubscription(null, null, bdtMismatch, "127.0.0.1"))
                .isInstanceOf(CurrencyMismatchException.class);

        // DRAFT plan version rejected as PLAN_VERSION_NOT_ELIGIBLE
        UUID draftVerId = UUID.randomUUID();
        when(planQueryApi.findPlanVersion(orgId, draftVerId)).thenReturn(Optional.of(
                new PricingPlanVersionResponse(draftVerId, starterPlanId, orgId, "STARTER", "STARTER",
                        2, PricingPlanVersionStatus.DRAFT, BillingCycle.MONTHLY, CurrencyCode.USD,
                        null, null, null, null, List.of())));
        var draftReq = new CreateSubscriptionRequest(customerId, draftVerId, 1, null, false, false, null, null);
        assertThatThrownBy(() -> service.createSubscription(null, null, draftReq, "127.0.0.1"))
                .isInstanceOf(SubscriptionException.class)
                .satisfies(e -> assertThat(((SubscriptionException) e).getErrorCode())
                        .isEqualTo(SubscriptionErrorCode.PLAN_VERSION_NOT_ELIGIBLE));

        // PENDING creation
        var pendingReq = new CreateSubscriptionRequest(customerId, starterVerId, 1, null, true, false, null, null);
        SubscriptionResponse pending = service.createSubscription(null, null, pendingReq, "127.0.0.1");
        assertThat(pending.status()).isEqualTo(SubscriptionStatus.PENDING);
        assertThat(pending.usageEligible()).isFalse();
    }

    @Test
    void startsTrialAndExecutesConversionAndExpirationAndIsolatesBatchFailures() {
        // Trial using registered default TrialConfigurationEntity
        when(trialConfigRepo.findByOrganizationIdAndPricingPlanVersionId(orgId, starterVerId))
                .thenReturn(Optional.of(new TrialConfigurationEntity(
                        UUID.randomUUID(), orgId, starterVerId, 14, true, true, nowRef.get(), nowRef.get())));

        var trialReq = new CreateSubscriptionRequest(customerId, starterVerId, 1, null, false, true, null, CurrencyCode.USD);
        SubscriptionResponse trialRes = service.createSubscription(null, null, trialReq, "127.0.0.1");
        assertThat(trialRes.status()).isEqualTo(SubscriptionStatus.TRIALING);
        assertThat(trialRes.trialEnd()).isEqualTo(Instant.parse("2026-04-15T00:00:00Z"));
        assertThat(trialRes.usageEligible()).isTrue();

        // Due auto-convert trial -> ACTIVE starting on trialEnd
        SubscriptionEntity subAuto = buildEntity(
                SubscriptionStatus.TRIALING, starterPlanId, starterVerId, 1,
                Instant.parse("2026-04-01T00:00:00Z"), Instant.parse("2026-04-15T00:00:00Z"), true);
        subAuto.convertTrial(Instant.parse("2026-04-01T00:00:00Z"), Instant.parse("2026-04-15T00:00:00Z"), 1, Instant.parse("2026-04-01T00:00:00Z"), nowRef.get());
        // Build fresh trialing entity directly
        SubscriptionEntity dueConvert = new SubscriptionEntity(
                UUID.randomUUID(), orgId, customerId, starterPlanId, starterVerId,
                CurrencyCode.USD, BillingCycle.MONTHLY, SubscriptionStatus.TRIALING,
                1, true, 1, Instant.parse("2026-04-01T00:00:00Z"),
                Instant.parse("2026-04-01T00:00:00Z"), Instant.parse("2026-04-01T00:00:00Z"),
                Instant.parse("2026-04-15T00:00:00Z"), Instant.parse("2026-04-15T00:00:00Z"),
                Instant.parse("2026-04-01T00:00:00Z"), Instant.parse("2026-04-15T00:00:00Z"),
                true, true, nowRef.get(), nowRef.get());

        SubscriptionPeriodEntity openTrialPeriod = new SubscriptionPeriodEntity(
                UUID.randomUUID(), orgId, dueConvert.getId(), starterVerId, 0,
                Instant.parse("2026-04-01T00:00:00Z"), Instant.parse("2026-04-15T00:00:00Z"),
                Instant.parse("2026-04-18T00:00:00Z"), true, SubscriptionPeriodStatus.OPEN, nowRef.get());
        when(periodRepo.findFirstBySubscriptionIdAndStatusOrderByPeriodIndexDesc(dueConvert.getId(), SubscriptionPeriodStatus.OPEN))
                .thenReturn(Optional.of(openTrialPeriod));

        Instant conversionNow = Instant.parse("2026-04-15T01:00:00Z");
        SubscriptionStatus convertedStatus = service.processDueTrial(dueConvert, conversionNow);
        assertThat(convertedStatus).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(dueConvert.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(dueConvert.getCurrentPeriodStart()).isEqualTo(Instant.parse("2026-04-15T00:00:00Z"));
        assertThat(dueConvert.getCurrentPeriodEnd()).isEqualTo(Instant.parse("2026-05-15T00:00:00Z"));
        assertThat(openTrialPeriod.getStatus()).isEqualTo(SubscriptionPeriodStatus.CLOSED_IN_GRACE);

        // Non-auto-convert trial expires cleanly
        SubscriptionEntity dueExpire = new SubscriptionEntity(
                UUID.randomUUID(), orgId, customerId, starterPlanId, starterVerId,
                CurrencyCode.USD, BillingCycle.MONTHLY, SubscriptionStatus.TRIALING,
                1, false, 1, Instant.parse("2026-04-01T00:00:00Z"),
                Instant.parse("2026-04-01T00:00:00Z"), Instant.parse("2026-04-01T00:00:00Z"),
                Instant.parse("2026-04-15T00:00:00Z"), null,
                Instant.parse("2026-04-01T00:00:00Z"), Instant.parse("2026-04-15T00:00:00Z"),
                false, false, nowRef.get(), nowRef.get());
        assertThat(service.processDueTrial(dueExpire, conversionNow)).isEqualTo(SubscriptionStatus.EXPIRED);
        assertThat(dueExpire.isUsageEligible()).isFalse();

        // Batch processor isolates per-item exceptions without aborting remaining items
        UUID badTrialId = UUID.randomUUID();
        UUID goodTrialId = UUID.randomUUID();
        when(subscriptionRepo.findDueTrialIds(any(), eq(100))).thenReturn(List.of(badTrialId, goodTrialId));
        when(subscriptionRepo.findDueActivePeriodIds(any(), eq(100))).thenReturn(List.of());
        var singleExecutor = mock(SingleSubscriptionLifecycleExecutor.class);
        when(singleExecutor.processSingleTrial(eq(badTrialId), any())).thenThrow(new RuntimeException("Simulated DB lock error"));
        when(singleExecutor.processSingleTrial(eq(goodTrialId), any())).thenReturn(SubscriptionStatus.ACTIVE);
        when(subscriptionRepo.countByStatus(SubscriptionStatus.ACTIVE)).thenReturn(5L);

        var processor = new SubscriptionLifecycleBatchProcessor(
                subscriptionRepo, singleExecutor,
                new MeterFlowSubscriptionProperties(false, 60_000L, 100, true, Duration.ofDays(30)),
                () -> conversionNow,
                new SubscriptionMetrics(new SimpleMeterRegistry()));
        var batchResult = processor.processDueBatch();
        assertThat(batchResult.failures()).isEqualTo(1);
        assertThat(batchResult.trialsConverted()).isEqualTo(1);
    }

    @Test
    void executesImmediateUpgradeWithProrationSchedulesEopChangesAndBlocksDisabledDowngrades() {
        Instant pStart = Instant.parse("2026-04-01T00:00:00Z");
        Instant pEnd = Instant.parse("2026-05-01T00:00:00Z");
        Instant mid = Instant.parse("2026-04-16T00:00:00Z");
        nowRef.set(mid);

        SubscriptionEntity activeSub = buildEntity(
                SubscriptionStatus.ACTIVE, starterPlanId, starterVerId, 1, pStart, pEnd, false);
        // Starter recurring (1 seat) = 500 + 100 = 600.00; Pro (2 seats) = 1500 + 400 = 1900.00
        // Remaining 50% => unused = 300.00, new = 950.00, net = +650.00 USD
        when(subscriptionRepo.findByIdAndOrganizationId(activeSub.getId(), orgId)).thenReturn(Optional.of(activeSub));
        SubscriptionPeriodEntity openPeriod = new SubscriptionPeriodEntity(
                UUID.randomUUID(), orgId, activeSub.getId(), starterVerId, 0,
                pStart, pEnd, pEnd.plusSeconds(72 * 3600L), false, SubscriptionPeriodStatus.OPEN, pStart);
        when(periodRepo.findFirstBySubscriptionIdAndStatusOrderByPeriodIndexDesc(activeSub.getId(), SubscriptionPeriodStatus.OPEN))
                .thenReturn(Optional.of(openPeriod));

        var upgradeReq = new SubscriptionChangeRequest(
                proVerId, ChangeTiming.IMMEDIATE, 2, null, null, "Upgrade mid-cycle");
        var changeResp = service.requestPlanChange(null, activeSub.getId(), "up-1", upgradeReq, "127.0.0.1");

        assertThat(changeResp.status()).isEqualTo(SubscriptionChangeStatus.APPLIED);
        assertThat(changeResp.changeType()).isEqualTo(SubscriptionChangeType.PLAN_UPGRADE);
        assertThat(changeResp.prorationAdjustment()).isNotNull();
        assertThat(changeResp.prorationAdjustment().netAdjustmentAmount()).isEqualByComparingTo("650.00");
        assertThat(activeSub.getPricingPlanVersionId()).isEqualTo(proVerId);
        assertThat(activeSub.getSeatCount()).isEqualTo(2);
        assertThat(openPeriod.getPricingPlanVersionId()).isEqualTo(proVerId);

        ArgumentCaptor<ProrationAdjustmentEntity> prorationCaptor = ArgumentCaptor.forClass(ProrationAdjustmentEntity.class);
        verify(prorationRepo).save(prorationCaptor.capture());
        assertThat(prorationCaptor.getValue().getNetAdjustmentAmount()).isEqualByComparingTo("650.00");

        // Disallowed immediate downgrade throws INVALID_SUBSCRIPTION_CHANGE
        var downgradeReq = new SubscriptionChangeRequest(
                starterVerId, ChangeTiming.IMMEDIATE, 1, null, null, "Immediate downgrade blocked");
        assertThatThrownBy(() -> serviceNoImmediateDowngrade.requestPlanChange(
                null, activeSub.getId(), null, downgradeReq, "127.0.0.1"))
                .isInstanceOf(SubscriptionException.class)
                .satisfies(e -> assertThat(((SubscriptionException) e).getErrorCode())
                        .isEqualTo(SubscriptionErrorCode.INVALID_SUBSCRIPTION_CHANGE));

        // EOP downgrade allowed, schedules PENDING change without immediate proration
        var eopDowngrade = new SubscriptionChangeRequest(
                starterVerId, ChangeTiming.END_OF_PERIOD, 1, null, null, "Scheduled EOP downgrade");
        var scheduledResp = serviceNoImmediateDowngrade.requestPlanChange(
                null, activeSub.getId(), null, eopDowngrade, "127.0.0.1");
        assertThat(scheduledResp.status()).isEqualTo(SubscriptionChangeStatus.PENDING);
        assertThat(scheduledResp.effectiveAt()).isEqualTo(pEnd);
        assertThat(scheduledResp.prorationAdjustment()).isNull();

        // Duplicate identical EOP change rejected
        SubscriptionChangeEntity existingPending = new SubscriptionChangeEntity(
                scheduledResp.id(), orgId, activeSub.getId(),
                SubscriptionChangeType.PLAN_DOWNGRADE, ChangeTiming.END_OF_PERIOD, SubscriptionChangeStatus.PENDING,
                proPlanId, proVerId, starterPlanId, starterVerId, 2, 1, pEnd, null, "existing", "owner", null, mid, mid);
        when(changeRepo.findBySubscriptionIdAndStatusOrderByCreatedAtAsc(activeSub.getId(), SubscriptionChangeStatus.PENDING))
                .thenReturn(List.of(existingPending));
        assertThatThrownBy(() -> service.requestPlanChange(null, activeSub.getId(), null, eopDowngrade, "127.0.0.1"))
                .isInstanceOf(SubscriptionException.class)
                .satisfies(e -> assertThat(((SubscriptionException) e).getErrorCode())
                        .isEqualTo(SubscriptionErrorCode.DUPLICATE_SUBSCRIPTION_CHANGE));

        // Apply due EOP change at period rollover
        Instant renewalNow = Instant.parse("2026-05-01T00:05:00Z");
        var outcome = service.processDueActivePeriodEnd(activeSub, renewalNow);
        assertThat(outcome.renewed()).isTrue();
        assertThat(outcome.changeApplied()).isTrue();
        assertThat(existingPending.getStatus()).isEqualTo(SubscriptionChangeStatus.APPLIED);
        assertThat(activeSub.getPricingPlanVersionId()).isEqualTo(starterVerId);
        assertThat(activeSub.getSeatCount()).isEqualTo(1);
        assertThat(activeSub.getCurrentPeriodStart()).isEqualTo(Instant.parse("2026-05-01T00:00:00Z"));
        assertThat(activeSub.getCurrentPeriodEnd()).isEqualTo(Instant.parse("2026-06-01T00:00:00Z"));
    }

    @Test
    void handlesPauseResumeCancellationAndRejectsInvalidOperationsOnPausedOrTerminalState() {
        Instant pStart = Instant.parse("2026-04-01T00:00:00Z");
        Instant pEnd = Instant.parse("2026-05-01T00:00:00Z");
        nowRef.set(Instant.parse("2026-04-10T00:00:00Z"));

        SubscriptionEntity sub = buildEntity(
                SubscriptionStatus.ACTIVE, starterPlanId, starterVerId, 1, pStart, pEnd, false);
        when(subscriptionRepo.findByIdAndOrganizationId(sub.getId(), orgId)).thenReturn(Optional.of(sub));

        // Pause disables usageEligible & preserves anchorDay
        SubscriptionResponse paused = service.pauseSubscription(
                null, sub.getId(), "p1", new PauseSubscriptionRequest("Seasonal freeze"), "127.0.0.1");
        assertThat(paused.status()).isEqualTo(SubscriptionStatus.PAUSED);
        assertThat(paused.usageEligible()).isFalse();
        assertThat(paused.anchorDay()).isEqualTo(1);

        // Duplicate pause fails cleanly with INVALID_STATE_TRANSITION
        assertThatThrownBy(() -> service.pauseSubscription(null, sub.getId(), "p2", null, "127.0.0.1"))
                .isInstanceOf(SubscriptionException.class)
                .satisfies(e -> assertThat(((SubscriptionException) e).getErrorCode())
                        .isEqualTo(SubscriptionErrorCode.INVALID_STATE_TRANSITION));

        // Resume inside current period preserves window
        nowRef.set(Instant.parse("2026-04-20T00:00:00Z"));
        SubscriptionResponse resumed = service.resumeSubscription(null, sub.getId(), "r1", "127.0.0.1");
        assertThat(resumed.status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(resumed.usageEligible()).isTrue();
        assertThat(resumed.currentPeriodEnd()).isEqualTo(pEnd);

        // EOP cancel keeps ACTIVE until boundary
        SubscriptionResponse eopCancelled = service.cancelSubscription(
                null, sub.getId(), "c1", new CancelSubscriptionRequest(CancellationTiming.END_OF_PERIOD, "Churn"), "127.0.0.1");
        assertThat(eopCancelled.status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(eopCancelled.cancelAtPeriodEnd()).isTrue();

        // Scheduler executes EOP cancellation at boundary -> CANCELLED & usageEligible false
        var cancelOutcome = service.processDueActivePeriodEnd(sub, pEnd.plusSeconds(60));
        assertThat(cancelOutcome.cancelled()).isTrue();
        assertThat(sub.getStatus()).isEqualTo(SubscriptionStatus.CANCELLED);
        assertThat(sub.isUsageEligible()).isFalse();

        // Terminal CANCELLED state forbids resume/pause/cancel
        assertThatThrownBy(() -> service.resumeSubscription(null, sub.getId(), null, "127.0.0.1"))
                .isInstanceOf(SubscriptionException.class)
                .satisfies(e -> assertThat(((SubscriptionException) e).getErrorCode())
                        .isEqualTo(SubscriptionErrorCode.INVALID_STATE_TRANSITION));
    }

    private void stubPublishedPlan(
            UUID planId, UUID versionId, String code, CurrencyCode currency,
            BillingCycle cycle, String flatFee, String seatFee
    ) {
        when(planQueryApi.findPlan(orgId, planId)).thenReturn(Optional.of(
                new PricingPlanResponse(planId, orgId, code, code, null, currency,
                        PricingPlanStatus.ACTIVE, 0L, Instant.now(), Instant.now())));
        when(planQueryApi.findPlanVersion(orgId, versionId)).thenReturn(Optional.of(
                new PricingPlanVersionResponse(versionId, planId, orgId, code, code, 1,
                        PricingPlanVersionStatus.PUBLISHED, cycle, currency,
                        Instant.now(), Instant.now(), null, null,
                        List.of(
                                new PricingComponentResponse(
                                        UUID.randomUUID(), 1, "Flat", null, BuiltInChargeTypes.FLAT_FEE,
                                        null, null, true, false,
                                        new ChargeConfigurationSpec(currency, new BigDecimal(flatFee), null, null, null, null, null, false, null),
                                        List.of(), null, null),
                                new PricingComponentResponse(
                                        UUID.randomUUID(), 2, "Seats", null, BuiltInChargeTypes.PER_SEAT,
                                        null, null, true, false,
                                        new ChargeConfigurationSpec(currency, null, null, null, null, null, new BigDecimal(seatFee), true, null),
                                        List.of(), null, null)
                        ))));
    }

    private SubscriptionEntity buildEntity(
            SubscriptionStatus status, UUID planId, UUID versionId, int seats,
            Instant start, Instant end, boolean trial
    ) {
        BillingCycleAnchor anchor = BillingCycleAnchor.fromInstant(start);
        return new SubscriptionEntity(
                UUID.randomUUID(), orgId, customerId, planId, versionId,
                CurrencyCode.USD, BillingCycle.MONTHLY, status, seats,
                status == SubscriptionStatus.ACTIVE || (status == SubscriptionStatus.TRIALING && trial),
                anchor.anchorDay(), anchor.anchorTimestamp(),
                start, start, end, end,
                trial ? start : null, trial ? end : null,
                trial, trial, start, start);
    }
}
