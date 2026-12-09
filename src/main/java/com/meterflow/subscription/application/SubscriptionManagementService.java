package com.meterflow.subscription.application;

import com.meterflow.catalogue.api.PlanCatalogueQueryApi;
import com.meterflow.catalogue.api.PricingPlanResponse;
import com.meterflow.catalogue.api.PricingPlanStatus;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CommandIdempotencyApi;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.domain.CurrencyMismatchException;
import com.meterflow.shared.domain.Money;
import com.meterflow.subscription.api.BillableSubscriptionPeriod;
import com.meterflow.subscription.api.CancelSubscriptionRequest;
import com.meterflow.subscription.api.CancellationTiming;
import com.meterflow.subscription.api.ChangeTiming;
import com.meterflow.subscription.api.CreateSubscriptionRequest;
import com.meterflow.subscription.api.CreateTrialConfigurationRequest;
import com.meterflow.subscription.api.PauseSubscriptionRequest;
import com.meterflow.subscription.api.ProrationAdjustmentResponse;
import com.meterflow.subscription.api.SubscriptionChangeRequest;
import com.meterflow.subscription.api.SubscriptionChangeResponse;
import com.meterflow.subscription.api.SubscriptionChangeStatus;
import com.meterflow.subscription.api.SubscriptionChangeType;
import com.meterflow.subscription.api.SubscriptionChangedEvent;
import com.meterflow.subscription.api.SubscriptionCreatedEvent;
import com.meterflow.subscription.api.SubscriptionHistoryEventType;
import com.meterflow.subscription.api.SubscriptionHistoryResponse;
import com.meterflow.subscription.api.SubscriptionOperation;
import com.meterflow.subscription.api.SubscriptionPeriodClosedEvent;
import com.meterflow.subscription.api.SubscriptionPeriodResponse;
import com.meterflow.subscription.api.SubscriptionPeriodStatus;
import com.meterflow.subscription.api.SubscriptionQueryApi;
import com.meterflow.subscription.api.SubscriptionResponse;
import com.meterflow.subscription.api.SubscriptionStatus;
import com.meterflow.subscription.api.TrialConfigurationResponse;
import com.meterflow.subscription.api.TrialConvertedEvent;
import com.meterflow.subscription.api.TrialExpiredEvent;
import com.meterflow.subscription.domain.BillingCycleAnchor;
import com.meterflow.subscription.domain.BillingPeriodCalculator;
import com.meterflow.subscription.domain.ProrationCalculator;
import com.meterflow.subscription.domain.SubscriptionErrorCode;
import com.meterflow.subscription.domain.SubscriptionException;
import com.meterflow.subscription.domain.SubscriptionPeriodWindow;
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
import io.micrometer.core.instrument.Timer;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Core transactional orchestration service for subscription provisioning, trial lifecycle,
 * upgrades/downgrades, mid-cycle proration, pause/resume, cancellation, and history inspection.
 */
@Service
public class SubscriptionManagementService implements SubscriptionQueryApi {

    private static final Set<SubscriptionStatus> NON_TERMINAL_STATUSES = EnumSet.of(
            SubscriptionStatus.PENDING,
            SubscriptionStatus.TRIALING,
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.PAUSED,
            SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.SUSPENDED
    );

    private final SubscriptionJpaRepository subscriptionRepository;
    private final SubscriptionPeriodJpaRepository periodRepository;
    private final SubscriptionChangeJpaRepository changeRepository;
    private final ProrationAdjustmentJpaRepository prorationRepository;
    private final SubscriptionHistoryJpaRepository historyRepository;
    private final TrialConfigurationJpaRepository trialConfigRepository;
    private final PlanCatalogueQueryApi planCatalogueQueryApi;
    private final SubscriptionStateMachine stateMachine;
    private final BillingPeriodCalculator periodCalculator;
    private final ProrationCalculator prorationCalculator;
    private final SubscriptionHistoryRecorder historyRecorder;
    private final SubscriptionOrganizationContextResolver organizationContextResolver;
    private final CommandIdempotencyApi commandIdempotencyApi;
    private final ApplicationEventPublisher eventPublisher;
    private final AuditRecorder auditRecorder;
    private final ClockProvider clockProvider;
    private final SubscriptionMetrics metrics;
    private final MeterFlowSubscriptionProperties properties;

    public SubscriptionManagementService(
            SubscriptionJpaRepository subscriptionRepository,
            SubscriptionPeriodJpaRepository periodRepository,
            SubscriptionChangeJpaRepository changeRepository,
            ProrationAdjustmentJpaRepository prorationRepository,
            SubscriptionHistoryJpaRepository historyRepository,
            TrialConfigurationJpaRepository trialConfigRepository,
            PlanCatalogueQueryApi planCatalogueQueryApi,
            SubscriptionStateMachine stateMachine,
            BillingPeriodCalculator periodCalculator,
            ProrationCalculator prorationCalculator,
            SubscriptionHistoryRecorder historyRecorder,
            SubscriptionOrganizationContextResolver organizationContextResolver,
            CommandIdempotencyApi commandIdempotencyApi,
            ApplicationEventPublisher eventPublisher,
            AuditRecorder auditRecorder,
            ClockProvider clockProvider,
            SubscriptionMetrics metrics,
            MeterFlowSubscriptionProperties properties
    ) {
        this.subscriptionRepository = subscriptionRepository;
        this.periodRepository = periodRepository;
        this.changeRepository = changeRepository;
        this.prorationRepository = prorationRepository;
        this.historyRepository = historyRepository;
        this.trialConfigRepository = trialConfigRepository;
        this.planCatalogueQueryApi = planCatalogueQueryApi;
        this.stateMachine = stateMachine;
        this.periodCalculator = periodCalculator;
        this.prorationCalculator = prorationCalculator;
        this.historyRecorder = historyRecorder;
        this.organizationContextResolver = organizationContextResolver;
        this.commandIdempotencyApi = commandIdempotencyApi;
        this.eventPublisher = eventPublisher;
        this.auditRecorder = auditRecorder;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
        this.properties = properties;
    }

    @Transactional
    public SubscriptionResponse createSubscription(
            String organizationHeader,
            String idempotencyKey,
            CreateSubscriptionRequest request,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        return commandIdempotencyApi.execute(
                "SUBSCRIPTION_CREATE",
                tenant.organizationId(),
                idempotencyKey,
                request,
                201,
                SubscriptionResponse.class,
                properties.idempotencyTtl(),
                () -> doCreateSubscription(tenant, request, clientIp)
        ).response();
    }

    @Transactional
    public TrialConfigurationResponse upsertTrialConfiguration(
            String organizationHeader,
            CreateTrialConfigurationRequest request,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);
        validatePublishedEligiblePlanVersion(tenant.organizationId(), request.pricingPlanVersionId(), null);

        Instant now = clockProvider.now();
        TrialConfigurationEntity entity = trialConfigRepository
                .findByOrganizationIdAndPricingPlanVersionId(tenant.organizationId(), request.pricingPlanVersionId())
                .map(existing -> {
                    existing.update(request.trialDays(), request.isAutoConvertToPaid(), request.isUsageIncludedDuringTrial(), now);
                    return existing;
                })
                .orElseGet(() -> new TrialConfigurationEntity(
                        UuidV7Generator.next(),
                        tenant.organizationId(),
                        request.pricingPlanVersionId(),
                        request.trialDays(),
                        request.isAutoConvertToPaid(),
                        request.isUsageIncludedDuringTrial(),
                        now,
                        now
                ));
        trialConfigRepository.save(entity);

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.organizationId(),
                "TRIAL_CONFIGURATION_SAVED",
                "TRIAL_CONFIGURATION",
                entity.getId(),
                Map.of("pricingPlanVersionId", entity.getPricingPlanVersionId(), "trialDays", entity.getTrialDays()),
                clientIp
        ));
        return SubscriptionMapper.toTrialConfigResponse(entity);
    }

    @Transactional(readOnly = true)
    public PagedResponse<SubscriptionResponse> listSubscriptions(
            String organizationHeader,
            UUID customerId,
            SubscriptionStatus status,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<SubscriptionEntity> rows = subscriptionRepository.searchSubscriptions(
                tenant.organizationId(), customerId, status, pageable);
        return PagedResponse.from(rows.map(SubscriptionMapper::toResponse));
    }

    @Transactional(readOnly = true)
    public SubscriptionResponse getSubscription(String organizationHeader, UUID subscriptionId) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        SubscriptionEntity entity = requireTenantSubscription(subscriptionId, tenant.organizationId());
        return SubscriptionMapper.toResponse(entity);
    }

    @Transactional(readOnly = true)
    public List<SubscriptionPeriodResponse> listPeriods(String organizationHeader, UUID subscriptionId) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        requireTenantSubscription(subscriptionId, tenant.organizationId());
        return periodRepository.findBySubscriptionIdOrderByPeriodIndexDesc(subscriptionId).stream()
                .map(SubscriptionMapper::toPeriodResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public PagedResponse<SubscriptionHistoryResponse> getHistory(
            String organizationHeader,
            UUID subscriptionId,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        requireTenantSubscription(subscriptionId, tenant.organizationId());
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        return PagedResponse.from(
                historyRepository.findBySubscriptionIdAndOrganizationIdOrderByCreatedAtDesc(
                                subscriptionId, tenant.organizationId(), pageable)
                        .map(SubscriptionMapper::toHistoryResponse)
        );
    }

    @Transactional(readOnly = true)
    public PagedResponse<SubscriptionChangeResponse> listChanges(
            String organizationHeader,
            UUID subscriptionId,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        requireTenantSubscription(subscriptionId, tenant.organizationId());
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        return PagedResponse.from(
                changeRepository.findBySubscriptionIdAndOrganizationIdOrderByCreatedAtDesc(
                                subscriptionId, tenant.organizationId(), pageable)
                        .map(change -> {
                            ProrationAdjustmentResponse proration = prorationRepository
                                    .findBySubscriptionChangeIdAndOrganizationId(change.getId(), tenant.organizationId())
                                    .map(SubscriptionMapper::toProrationResponse)
                                    .orElse(null);
                            return SubscriptionMapper.toChangeResponse(change, proration);
                        })
        );
    }

    @Transactional(readOnly = true)
    public PagedResponse<ProrationAdjustmentResponse> listProrationAdjustments(
            String organizationHeader,
            UUID subscriptionId,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        requireTenantSubscription(subscriptionId, tenant.organizationId());
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        return PagedResponse.from(
                prorationRepository.findBySubscriptionIdAndOrganizationIdOrderByCalculatedAtDesc(
                                subscriptionId, tenant.organizationId(), pageable)
                        .map(SubscriptionMapper::toProrationResponse)
        );
    }

    @Transactional
    public SubscriptionResponse activatePending(String organizationHeader, UUID subscriptionId, String clientIp) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);
        SubscriptionEntity sub = requireTenantSubscription(subscriptionId, tenant.organizationId());
        SubscriptionStatus fromStatus = sub.getStatus();
        SubscriptionStatus toStatus = validateTransitionWithFailureHistory(
                sub, SubscriptionOperation.ACTIVATE, tenant.actorUserId(), tenant.actorEmail());

        Instant now = clockProvider.now();
        BillingCycleAnchor anchor = BillingCycleAnchor.fromInstant(now);
        SubscriptionPeriodWindow firstPeriod = periodCalculator.periodForIndex(anchor, sub.getBillingCycle(), 0);
        sub.activateFromPending(firstPeriod.periodStart(), firstPeriod.periodEnd(), anchor.anchorDay(), anchor.anchorTimestamp(), now);
        subscriptionRepository.save(sub);

        createOpenPeriod(sub, firstPeriod, false, now);
        historyRecorder.record(
                sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.ACTIVATED,
                fromStatus, toStatus, sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(),
                now, tenant.actorUserId(), tenant.actorEmail(), "Activated pending subscription", Map.of());
        eventPublisher.publishEvent(new SubscriptionChangedEvent(
                sub.getId(), sub.getOrganizationId(), null, SubscriptionHistoryEventType.ACTIVATED,
                fromStatus, toStatus, sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(), now));
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "SUBSCRIPTION_ACTIVATED", "SUBSCRIPTION", sub.getId(), Map.of(), clientIp));
        return SubscriptionMapper.toResponse(sub);
    }

    @Transactional
    public SubscriptionResponse startTrialOnPending(
            String organizationHeader,
            UUID subscriptionId,
            com.meterflow.subscription.api.TrialConfigRequest trialConfig,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);
        SubscriptionEntity sub = requireTenantSubscription(subscriptionId, tenant.organizationId());
        SubscriptionStatus fromStatus = sub.getStatus();
        SubscriptionStatus toStatus = validateTransitionWithFailureHistory(
                sub, SubscriptionOperation.START_TRIAL, tenant.actorUserId(), tenant.actorEmail());

        ResolvedTrialSettings trialSettings = trialConfig != null
                ? new ResolvedTrialSettings(
                        trialConfig.trialDays(),
                        trialConfig.isAutoConvertToPaid(),
                        trialConfig.isUsageIncludedDuringTrial())
                : trialConfigRepository
                        .findByOrganizationIdAndPricingPlanVersionId(tenant.organizationId(), sub.getPricingPlanVersionId())
                        .map(cfg -> new ResolvedTrialSettings(
                                cfg.getTrialDays(), cfg.isAutoConvertToPaid(), cfg.isUsageIncludedDuringTrial()))
                        .orElseThrow(() -> new SubscriptionException(
                                SubscriptionErrorCode.INVALID_TRIAL_CONFIGURATION,
                                "Trial requested but no trialConfig provided or registered on pricing plan version."
                        ));

        Instant now = clockProvider.now();
        Instant trialEnd = periodCalculator.computeTrialEnd(now, trialSettings.trialDays());
        sub.startTrialFromPending(now, trialEnd, trialSettings.trialDays(), trialSettings.autoConvert(), trialSettings.usageIncluded(), now);
        subscriptionRepository.save(sub);

        createOpenPeriod(sub, SubscriptionPeriodWindow.of(now, trialEnd), true, now);
        historyRecorder.record(
                sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.TRIAL_STARTED,
                fromStatus, toStatus, sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(),
                now, tenant.actorUserId(), tenant.actorEmail(), "Started trial from PENDING", Map.of());
        eventPublisher.publishEvent(new SubscriptionChangedEvent(
                sub.getId(), sub.getOrganizationId(), null, SubscriptionHistoryEventType.TRIAL_STARTED,
                fromStatus, toStatus, sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(), now));
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "SUBSCRIPTION_TRIAL_STARTED", "SUBSCRIPTION", sub.getId(), Map.of(), clientIp));
        return SubscriptionMapper.toResponse(sub);
    }

    @Transactional
    public SubscriptionChangeResponse requestPlanChange(
            String organizationHeader,
            UUID subscriptionId,
            String idempotencyKey,
            SubscriptionChangeRequest request,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        return commandIdempotencyApi.execute(
                "SUBSCRIPTION_CHANGE:" + subscriptionId,
                tenant.organizationId(),
                idempotencyKey,
                request,
                200,
                SubscriptionChangeResponse.class,
                properties.idempotencyTtl(),
                () -> doRequestPlanChange(tenant, subscriptionId, idempotencyKey, request, clientIp)
        ).response();
    }

    @Transactional
    public SubscriptionChangeResponse cancelScheduledChange(
            String organizationHeader,
            UUID subscriptionId,
            UUID changeId,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);
        SubscriptionEntity sub = requireTenantSubscription(subscriptionId, tenant.organizationId());
        SubscriptionChangeEntity change = changeRepository
                .findByIdAndSubscriptionIdAndOrganizationId(changeId, subscriptionId, tenant.organizationId())
                .orElseThrow(() -> new SubscriptionException(
                        SubscriptionErrorCode.SUBSCRIPTION_CHANGE_NOT_FOUND,
                        "Subscription change not found."
                ));
        if (change.getStatus() != SubscriptionChangeStatus.PENDING) {
            throw new SubscriptionException(
                    SubscriptionErrorCode.INVALID_STATE_TRANSITION,
                    "Only PENDING scheduled changes can be cancelled (current status: " + change.getStatus() + ")."
            );
        }

        Instant now = clockProvider.now();
        change.markCancelled(now);
        changeRepository.save(change);

        historyRecorder.record(
                sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.SCHEDULED_CHANGE_CANCELLED,
                sub.getStatus(), sub.getStatus(), change.getFromPlanVersionId(), change.getToPlanVersionId(),
                now, tenant.actorUserId(), tenant.actorEmail(), "Cancelled scheduled change", Map.of("changeId", change.getId()));
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "SUBSCRIPTION_CHANGE_CANCELLED", "SUBSCRIPTION_CHANGE", change.getId(), Map.of("subscriptionId", sub.getId()), clientIp));
        return SubscriptionMapper.toChangeResponse(change, null);
    }

    @Transactional
    public SubscriptionResponse pauseSubscription(
            String organizationHeader,
            UUID subscriptionId,
            String idempotencyKey,
            PauseSubscriptionRequest request,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        return commandIdempotencyApi.execute(
                "SUBSCRIPTION_PAUSE:" + subscriptionId,
                tenant.organizationId(),
                idempotencyKey,
                request != null ? request : Map.of(),
                200,
                SubscriptionResponse.class,
                properties.idempotencyTtl(),
                () -> doPause(tenant, subscriptionId, request, clientIp)
        ).response();
    }

    @Transactional
    public SubscriptionResponse resumeSubscription(
            String organizationHeader,
            UUID subscriptionId,
            String idempotencyKey,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        return commandIdempotencyApi.execute(
                "SUBSCRIPTION_RESUME:" + subscriptionId,
                tenant.organizationId(),
                idempotencyKey,
                Map.of("action", "resume"),
                200,
                SubscriptionResponse.class,
                properties.idempotencyTtl(),
                () -> doResume(tenant, subscriptionId, clientIp)
        ).response();
    }

    @Transactional
    public SubscriptionResponse cancelSubscription(
            String organizationHeader,
            UUID subscriptionId,
            String idempotencyKey,
            CancelSubscriptionRequest request,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        return commandIdempotencyApi.execute(
                "SUBSCRIPTION_CANCEL:" + subscriptionId,
                tenant.organizationId(),
                idempotencyKey,
                request,
                200,
                SubscriptionResponse.class,
                properties.idempotencyTtl(),
                () -> doCancel(tenant, subscriptionId, request, clientIp)
        ).response();
    }

    /**
     * Converts or expires one locked TRIALING subscription cleanly (used by bounded scheduler and deterministic ITs).
     */
    @Transactional
    public SubscriptionStatus processDueTrial(SubscriptionEntity sub, Instant now) {
        SubscriptionStatus fromStatus = sub.getStatus();
        boolean canConvert = false;
        PricingPlanVersionResponse planVersion = null;

        if (sub.isTrialAutoConvert()) {
            var planVerOpt = planCatalogueQueryApi.findPlanVersion(sub.getOrganizationId(), sub.getPricingPlanVersionId());
            if (planVerOpt.isPresent() && planVerOpt.get().status() == PricingPlanVersionStatus.PUBLISHED) {
                var planOpt = planCatalogueQueryApi.findPlan(sub.getOrganizationId(), planVerOpt.get().pricingPlanId());
                if (planOpt.isPresent() && planOpt.get().status() == PricingPlanStatus.ACTIVE) {
                    canConvert = true;
                    planVersion = planVerOpt.get();
                }
            }
        }

        // Close trial period cleanly
        periodRepository.findFirstBySubscriptionIdAndStatusOrderByPeriodIndexDesc(
                        sub.getId(), SubscriptionPeriodStatus.OPEN)
                .ifPresent(openPeriod -> {
                    openPeriod.closeInGrace(now);
                    periodRepository.save(openPeriod);
                    eventPublisher.publishEvent(new SubscriptionPeriodClosedEvent(
                            sub.getId(), openPeriod.getId(), sub.getOrganizationId(), sub.getCustomerId(),
                            openPeriod.getPricingPlanVersionId(), openPeriod.getPeriodStart(),
                            openPeriod.getPeriodEnd(), openPeriod.getGraceEndsAt()));
                });

        if (canConvert) {
            stateMachine.validateTransition(fromStatus, SubscriptionOperation.TRIAL_CONVERSION);
            Instant anchorInstant = sub.getTrialEnd() != null && !sub.getTrialEnd().isAfter(now) ? sub.getTrialEnd() : now;
            BillingCycleAnchor anchor = BillingCycleAnchor.fromInstant(anchorInstant);
            SubscriptionPeriodWindow firstPaid = periodCalculator.periodForIndex(anchor, planVersion.billingCycle(), 0);
            sub.convertTrial(firstPaid.periodStart(), firstPaid.periodEnd(), anchor.anchorDay(), anchor.anchorTimestamp(), now);
            subscriptionRepository.save(sub);

            createOpenPeriod(sub, firstPaid, false, now);
            historyRecorder.record(
                    sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.TRIAL_CONVERTED,
                    fromStatus, SubscriptionStatus.ACTIVE, sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(),
                    anchorInstant, null, "SCHEDULER", "Trial automatically converted to paid ACTIVE", Map.of());
            eventPublisher.publishEvent(new TrialConvertedEvent(
                    sub.getId(), sub.getOrganizationId(), sub.getCustomerId(), sub.getPricingPlanVersionId(),
                    anchorInstant, firstPaid.periodStart(), firstPaid.periodEnd()));
            eventPublisher.publishEvent(new SubscriptionChangedEvent(
                    sub.getId(), sub.getOrganizationId(), null, SubscriptionHistoryEventType.TRIAL_CONVERTED,
                    fromStatus, SubscriptionStatus.ACTIVE, sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(), anchorInstant));
            metrics.recordTrialConversion();
            return SubscriptionStatus.ACTIVE;
        } else {
            stateMachine.validateTransition(fromStatus, SubscriptionOperation.TRIAL_EXPIRATION);
            sub.expireTrial(now);
            subscriptionRepository.save(sub);

            Instant effectiveAt = sub.getTrialEnd() != null ? sub.getTrialEnd() : now;
            historyRecorder.record(
                    sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.TRIAL_EXPIRED,
                    fromStatus, SubscriptionStatus.EXPIRED, sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(),
                    effectiveAt, null, "SCHEDULER", "Trial expired without paid continuation", Map.of());
            eventPublisher.publishEvent(new TrialExpiredEvent(
                    sub.getId(), sub.getOrganizationId(), sub.getCustomerId(), sub.getPricingPlanVersionId(), effectiveAt));
            eventPublisher.publishEvent(new SubscriptionChangedEvent(
                    sub.getId(), sub.getOrganizationId(), null, SubscriptionHistoryEventType.TRIAL_EXPIRED,
                    fromStatus, SubscriptionStatus.EXPIRED, sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(), effectiveAt));
            metrics.recordTrialExpiration();
            return SubscriptionStatus.EXPIRED;
        }
    }

    /**
     * Executes scheduled EOP cancellation or applies pending EOP plan changes & opens next calendar period.
     */
    @Transactional
    public PeriodAdvanceOutcome processDueActivePeriodEnd(SubscriptionEntity sub, Instant now) {
        if (sub.isCancelAtPeriodEnd()) {
            stateMachine.validateTransition(sub.getStatus(), SubscriptionOperation.EXECUTE_SCHEDULED_CANCELLATION);
            Instant boundary = sub.getCurrentPeriodEnd() != null ? sub.getCurrentPeriodEnd() : now;
            closeOpenPeriod(sub, boundary);
            supersedePendingChanges(sub, now, "CANCELLED_BY_SCHEDULED_CANCELLATION");
            sub.executeScheduledCancellation(now);
            subscriptionRepository.save(sub);

            historyRecorder.record(
                    sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.CANCELLED,
                    SubscriptionStatus.ACTIVE, SubscriptionStatus.CANCELLED,
                    sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(),
                    boundary, null, "SCHEDULER", sub.getCancellationReason(), Map.of("scheduled", true));
            eventPublisher.publishEvent(new SubscriptionChangedEvent(
                    sub.getId(), sub.getOrganizationId(), null, SubscriptionHistoryEventType.CANCELLED,
                    SubscriptionStatus.ACTIVE, SubscriptionStatus.CANCELLED,
                    sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(), boundary));
            metrics.recordCancellation();
            return new PeriodAdvanceOutcome(false, true, false);
        }

        stateMachine.validateTransition(sub.getStatus(), SubscriptionOperation.RENEW_PERIOD);
        Instant completedBoundary = sub.getCurrentPeriodEnd() != null ? sub.getCurrentPeriodEnd() : now;
        closeOpenPeriod(sub, completedBoundary);

        boolean changeApplied = false;
        List<SubscriptionChangeEntity> pendingChanges = changeRepository
                .findBySubscriptionIdAndStatusOrderByCreatedAtAsc(sub.getId(), SubscriptionChangeStatus.PENDING);
        for (SubscriptionChangeEntity change : pendingChanges) {
            if (!change.getEffectiveAt().isAfter(now)) {
                UUID prevVersion = sub.getPricingPlanVersionId();
                var targetVersion = validatePublishedEligiblePlanVersion(
                        sub.getOrganizationId(), change.getToPlanVersionId(), sub.getCurrency());
                sub.applyPlanAndSeats(
                        targetVersion.pricingPlanId(), targetVersion.id(),
                        targetVersion.billingCycle(), change.getToSeatCount(), now);
                change.markApplied(now);
                changeRepository.save(change);
                changeApplied = true;
                metrics.recordPlanChange();

                historyRecorder.record(
                        sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.SCHEDULED_CHANGE_APPLIED,
                        SubscriptionStatus.ACTIVE, SubscriptionStatus.ACTIVE,
                        prevVersion, targetVersion.id(), change.getEffectiveAt(),
                        null, "SCHEDULER", change.getReason(), Map.of("changeId", change.getId()));
                eventPublisher.publishEvent(new SubscriptionChangedEvent(
                        sub.getId(), sub.getOrganizationId(), change.getId(),
                        SubscriptionHistoryEventType.SCHEDULED_CHANGE_APPLIED,
                        SubscriptionStatus.ACTIVE, SubscriptionStatus.ACTIVE,
                        prevVersion, targetVersion.id(), change.getEffectiveAt()));
            }
        }

        BillingCycleAnchor anchor = new BillingCycleAnchor(sub.getAnchorDay(), sub.getAnchorTimestamp());
        SubscriptionPeriodWindow nextWindow = periodCalculator.nextPeriodAfter(
                anchor, sub.getBillingCycle(), completedBoundary);

        sub.renewPeriod(nextWindow.periodStart(), nextWindow.periodEnd(), now);
        subscriptionRepository.save(sub);
        createOpenPeriod(sub, nextWindow, false, now);

        historyRecorder.record(
                sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.PERIOD_RENEWED,
                SubscriptionStatus.ACTIVE, SubscriptionStatus.ACTIVE,
                sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(),
                nextWindow.periodStart(), null, "SCHEDULER", "Renewed billing period",
                Map.of("periodStart", nextWindow.periodStart().toString(), "periodEnd", nextWindow.periodEnd().toString()));
        metrics.recordRenewal();
        return new PeriodAdvanceOutcome(true, false, changeApplied);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SubscriptionResponse> findSubscription(UUID organizationId, UUID subscriptionId) {
        return subscriptionRepository.findByIdAndOrganizationId(subscriptionId, organizationId)
                .map(SubscriptionMapper::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SubscriptionPeriodResponse> findOpenPeriod(UUID organizationId, UUID subscriptionId) {
        if (subscriptionRepository.findByIdAndOrganizationId(subscriptionId, organizationId).isEmpty()) {
            return Optional.empty();
        }
        return periodRepository.findFirstBySubscriptionIdAndStatusOrderByPeriodIndexDesc(
                        subscriptionId, SubscriptionPeriodStatus.OPEN)
                .map(SubscriptionMapper::toPeriodResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SubscriptionPeriodResponse> findPeriod(UUID organizationId, UUID periodId) {
        return periodRepository.findByIdAndOrganizationId(periodId, organizationId)
                .map(SubscriptionMapper::toPeriodResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProrationAdjustmentResponse> findProrationAdjustments(UUID organizationId, UUID subscriptionId) {
        if (subscriptionRepository.findByIdAndOrganizationId(subscriptionId, organizationId).isEmpty()) {
            return List.of();
        }
        return prorationRepository.findBySubscriptionIdOrderByCalculatedAtDesc(subscriptionId).stream()
                .map(SubscriptionMapper::toProrationResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<BillableSubscriptionPeriod> findBillablePeriods(
            UUID organizationId,
            Instant periodEndCutoff,
            UUID customerId,
            UUID subscriptionId
    ) {
        return periodRepository.findCandidateBillablePeriods(organizationId, periodEndCutoff).stream()
                .filter(p -> customerId == null || customerId.equals(p.customerId()))
                .filter(p -> subscriptionId == null || subscriptionId.equals(p.subscriptionId()))
                .filter(this::isSubscriptionPeriodBillable)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProrationAdjustmentResponse> findProrationAdjustmentsInWindow(
            UUID organizationId,
            UUID subscriptionId,
            Instant windowStart,
            Instant windowEnd
    ) {
        if (subscriptionRepository.findByIdAndOrganizationId(subscriptionId, organizationId).isEmpty()) {
            return List.of();
        }
        return prorationRepository.findBySubscriptionIdOrderByCalculatedAtDesc(subscriptionId).stream()
                .filter(a -> !a.getEffectiveAt().isBefore(windowStart) && !a.getEffectiveAt().isAfter(windowEnd))
                .map(SubscriptionMapper::toProrationResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<SubscriptionResponse> findCustomerSubscriptions(UUID organizationId, UUID customerId) {
        if (organizationId == null) {
            return List.of();
        }
        List<SubscriptionEntity> rows = customerId != null
                ? subscriptionRepository.findByOrganizationIdAndCustomerIdOrderByCreatedAtDescIdDesc(organizationId, customerId)
                : subscriptionRepository.findByOrganizationIdOrderByCreatedAtDescIdDesc(organizationId);
        return rows.stream().map(SubscriptionMapper::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<SubscriptionResponse> findSubscriptionsByStatuses(
            java.util.Collection<SubscriptionStatus> statuses,
            int page,
            int size
    ) {
        if (statuses == null || statuses.isEmpty()) {
            return List.of();
        }
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 200));
        return subscriptionRepository.findByStatusInOrderByUpdatedAtAscIdAsc(statuses, pageable)
                .map(SubscriptionMapper::toResponse)
                .getContent();
    }

    private boolean isSubscriptionPeriodBillable(BillableSubscriptionPeriod p) {
        SubscriptionStatus status = p.subscriptionStatus();
        if (status == SubscriptionStatus.PENDING
                || status == SubscriptionStatus.TRIALING
                || status == SubscriptionStatus.EXPIRED) {
            return false;
        }
        if (status == SubscriptionStatus.CANCELLED && p.cancelledAt() != null
                && !p.periodStart().isBefore(p.cancelledAt())) {
            return false;
        }
        if (status == SubscriptionStatus.PAUSED && p.pausedAt() != null
                && !p.periodStart().isBefore(p.pausedAt())) {
            return false;
        }
        return true;
    }

    private SubscriptionResponse doCreateSubscription(
            SubscriptionOrganizationContextResolver.AuthorizedTenant tenant,
            CreateSubscriptionRequest request,
            String clientIp
    ) {
        Timer.Sample sample = metrics.startSample();
        try {
            PricingPlanVersionResponse planVersion = validatePublishedEligiblePlanVersion(
                    tenant.organizationId(), request.pricingPlanVersionId(), request.expectedCurrency());

            if (subscriptionRepository.existsByOrganizationIdAndCustomerIdAndPricingPlanIdAndStatusIn(
                    tenant.organizationId(), request.customerId(), planVersion.pricingPlanId(), NON_TERMINAL_STATUSES)) {
                throw new SubscriptionException(
                        SubscriptionErrorCode.SUBSCRIPTION_ALREADY_EXISTS,
                        "Customer already holds a non-terminal subscription for this pricing plan."
                );
            }

            Instant now = clockProvider.now();
            Instant startAt = request.startAt() != null ? request.startAt() : now;
            BillingCycleAnchor anchor = BillingCycleAnchor.fromInstant(startAt);
            UUID subId = UuidV7Generator.next();

            SubscriptionEntity entity;
            SubscriptionHistoryEventType initialEventType;

            if (request.isStartPending()) {
                entity = new SubscriptionEntity(
                        subId, tenant.organizationId(), request.customerId(),
                        planVersion.pricingPlanId(), planVersion.id(), planVersion.currency(),
                        planVersion.billingCycle(), SubscriptionStatus.PENDING,
                        request.resolvedSeatCount(), false,
                        anchor.anchorDay(), anchor.anchorTimestamp(),
                        startAt, null, null, null,
                        null, null, false, true, now, now
                );
                initialEventType = SubscriptionHistoryEventType.CREATED;
                subscriptionRepository.save(entity);
            } else if (request.isStartTrial()) {
                ResolvedTrialSettings trialSettings = resolveTrialSettings(tenant.organizationId(), planVersion.id(), request);
                Instant trialEnd = periodCalculator.computeTrialEnd(startAt, trialSettings.trialDays());
                entity = new SubscriptionEntity(
                        subId, tenant.organizationId(), request.customerId(),
                        planVersion.pricingPlanId(), planVersion.id(), planVersion.currency(),
                        planVersion.billingCycle(), SubscriptionStatus.TRIALING,
                        request.resolvedSeatCount(), trialSettings.usageIncluded(),
                        anchor.anchorDay(), anchor.anchorTimestamp(),
                        startAt, startAt, trialEnd,
                        trialSettings.autoConvert() ? trialEnd : null,
                        startAt, trialEnd, trialSettings.autoConvert(), trialSettings.usageIncluded(),
                        now, now
                );
                initialEventType = SubscriptionHistoryEventType.TRIAL_STARTED;
                subscriptionRepository.save(entity);
                createOpenPeriod(entity, SubscriptionPeriodWindow.of(startAt, trialEnd), true, now);
            } else {
                SubscriptionPeriodWindow firstWindow = periodCalculator.periodForIndex(anchor, planVersion.billingCycle(), 0);
                entity = new SubscriptionEntity(
                        subId, tenant.organizationId(), request.customerId(),
                        planVersion.pricingPlanId(), planVersion.id(), planVersion.currency(),
                        planVersion.billingCycle(), SubscriptionStatus.ACTIVE,
                        request.resolvedSeatCount(), true,
                        anchor.anchorDay(), anchor.anchorTimestamp(),
                        startAt, firstWindow.periodStart(), firstWindow.periodEnd(), firstWindow.periodEnd(),
                        null, null, false, true, now, now
                );
                initialEventType = SubscriptionHistoryEventType.CREATED;
                subscriptionRepository.save(entity);
                createOpenPeriod(entity, firstWindow, false, now);
            }

            historyRecorder.record(
                    entity.getOrganizationId(), entity.getId(), initialEventType,
                    null, entity.getStatus(), null, entity.getPricingPlanVersionId(),
                    startAt, tenant.actorUserId(), tenant.actorEmail(),
                    "Subscription provisioned", Map.of("seatCount", entity.getSeatCount()));

            eventPublisher.publishEvent(new SubscriptionCreatedEvent(
                    entity.getId(), entity.getOrganizationId(), entity.getCustomerId(),
                    entity.getPricingPlanId(), entity.getPricingPlanVersionId(),
                    entity.getStatus(), entity.getCurrency(), entity.getStartedAt()));

            metrics.recordCreated(entity.getStatus());
            auditRecorder.record(new AuditEventCommand(
                    tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                    "SUBSCRIPTION_CREATED", "SUBSCRIPTION", entity.getId(),
                    Map.of("status", entity.getStatus().name(), "currency", entity.getCurrency().name()), clientIp));
            return SubscriptionMapper.toResponse(entity);
        } catch (DataIntegrityViolationException ex) {
            throw new SubscriptionException(
                    SubscriptionErrorCode.SUBSCRIPTION_ALREADY_EXISTS,
                    "Customer already holds a non-terminal subscription for this pricing plan."
            );
        } finally {
            metrics.stopTransitionTimer(sample);
        }
    }

    private SubscriptionChangeResponse doRequestPlanChange(
            SubscriptionOrganizationContextResolver.AuthorizedTenant tenant,
            UUID subscriptionId,
            String idempotencyKey,
            SubscriptionChangeRequest request,
            String clientIp
    ) {
        Timer.Sample sample = metrics.startSample();
        try {
            SubscriptionEntity sub = requireTenantSubscription(subscriptionId, tenant.organizationId());
            SubscriptionOperation requiredOp = request.timing() == ChangeTiming.IMMEDIATE
                    ? SubscriptionOperation.PLAN_CHANGE
                    : SubscriptionOperation.SCHEDULE_PLAN_CHANGE;
            validateTransitionWithFailureHistory(sub, requiredOp, tenant.actorUserId(), tenant.actorEmail());

            if (sub.isCancelAtPeriodEnd() && request.timing() == ChangeTiming.END_OF_PERIOD) {
                throw new SubscriptionException(
                        SubscriptionErrorCode.INVALID_STATE_TRANSITION,
                        "Cannot schedule end-of-period plan change when subscription is scheduled to cancel at period end."
                );
            }

            PricingPlanVersionResponse currentVersion = planCatalogueQueryApi
                    .findPlanVersion(tenant.organizationId(), sub.getPricingPlanVersionId())
                    .orElseThrow(() -> new SubscriptionException(
                            SubscriptionErrorCode.PLAN_VERSION_NOT_FOUND,
                            "Current subscription plan version was not found."
                    ));
            PricingPlanVersionResponse targetVersion = validatePublishedEligiblePlanVersion(
                    tenant.organizationId(), request.targetPlanVersionId(), sub.getCurrency());

            if (targetVersion.billingCycle() != sub.getBillingCycle()) {
                throw new SubscriptionException(
                        SubscriptionErrorCode.UNSUPPORTED_BILLING_CYCLE,
                        "Cannot change subscription from " + sub.getBillingCycle() + " to " + targetVersion.billingCycle() + "."
                );
            }

            int targetSeatCount = request.targetSeatCount() != null ? request.targetSeatCount() : sub.getSeatCount();
            if (targetVersion.id().equals(sub.getPricingPlanVersionId()) && targetSeatCount == sub.getSeatCount()) {
                throw new SubscriptionException(
                        SubscriptionErrorCode.INVALID_SUBSCRIPTION_CHANGE,
                        "Target pricing plan version and seat count match current active configuration."
                );
            }

            Money oldRecurring = prorationCalculator.extractRecurringAmount(currentVersion, sub.getSeatCount());
            Money newRecurring = prorationCalculator.extractRecurringAmount(targetVersion, targetSeatCount);
            SubscriptionChangeType changeType = resolveChangeType(request.requestedChangeType(), currentVersion, targetVersion, oldRecurring, newRecurring);

            if (request.timing() == ChangeTiming.IMMEDIATE
                    && changeType == SubscriptionChangeType.PLAN_DOWNGRADE
                    && !properties.allowImmediateDowngrades()) {
                throw new SubscriptionException(
                        SubscriptionErrorCode.INVALID_SUBSCRIPTION_CHANGE,
                        "Immediate downgrades are disabled by policy; schedule with END_OF_PERIOD timing."
                );
            }

            Instant now = clockProvider.now();
            if (request.timing() == ChangeTiming.END_OF_PERIOD) {
                List<SubscriptionChangeEntity> pending = changeRepository
                        .findBySubscriptionIdAndStatusOrderByCreatedAtAsc(sub.getId(), SubscriptionChangeStatus.PENDING);
                for (SubscriptionChangeEntity existing : pending) {
                    if (existing.getToPlanVersionId().equals(targetVersion.id())
                            && existing.getToSeatCount() == targetSeatCount) {
                        throw new SubscriptionException(
                                SubscriptionErrorCode.DUPLICATE_SUBSCRIPTION_CHANGE,
                                "An identical pending end-of-period change is already scheduled."
                        );
                    }
                    existing.markSuperseded(now);
                    changeRepository.save(existing);
                    historyRecorder.record(
                            sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.SCHEDULED_CHANGE_SUPERSEDED,
                            sub.getStatus(), sub.getStatus(), existing.getFromPlanVersionId(), existing.getToPlanVersionId(),
                            now, tenant.actorUserId(), tenant.actorEmail(), "Superseded by newer EOP change", Map.of("changeId", existing.getId()));
                }

                Instant boundary = sub.getCurrentPeriodEnd();
                SubscriptionChangeEntity scheduled = new SubscriptionChangeEntity(
                        UuidV7Generator.next(), tenant.organizationId(), sub.getId(),
                        changeType, ChangeTiming.END_OF_PERIOD, SubscriptionChangeStatus.PENDING,
                        sub.getPricingPlanId(), sub.getPricingPlanVersionId(),
                        targetVersion.pricingPlanId(), targetVersion.id(),
                        sub.getSeatCount(), targetSeatCount,
                        boundary, null, request.reason(), tenant.actorEmail(),
                        sanitizeOptionalKey(idempotencyKey), now, now
                );
                changeRepository.save(scheduled);

                historyRecorder.record(
                        sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.SCHEDULED_CHANGE_CREATED,
                        sub.getStatus(), sub.getStatus(), sub.getPricingPlanVersionId(), targetVersion.id(),
                        boundary, tenant.actorUserId(), tenant.actorEmail(), request.reason(),
                        Map.of("changeId", scheduled.getId(), "changeType", changeType.name()));
                return SubscriptionMapper.toChangeResponse(scheduled, null);
            }

            // IMMEDIATE change with exact time-based proration
            Instant effectiveAt = request.effectiveAt() != null ? request.effectiveAt() : now;
            ProrationCalculator.ProrationResult proration = prorationCalculator.calculate(
                    oldRecurring, newRecurring,
                    sub.getCurrentPeriodStart(), sub.getCurrentPeriodEnd(), effectiveAt, now);

            supersedePendingChanges(sub, now, "SUPERSEDED_BY_IMMEDIATE_CHANGE");

            SubscriptionChangeEntity appliedChange = new SubscriptionChangeEntity(
                    UuidV7Generator.next(), tenant.organizationId(), sub.getId(),
                    changeType, ChangeTiming.IMMEDIATE, SubscriptionChangeStatus.APPLIED,
                    sub.getPricingPlanId(), sub.getPricingPlanVersionId(),
                    targetVersion.pricingPlanId(), targetVersion.id(),
                    sub.getSeatCount(), targetSeatCount,
                    effectiveAt, now, request.reason(), tenant.actorEmail(),
                    sanitizeOptionalKey(idempotencyKey), now, now
            );
            changeRepository.save(appliedChange);

            ProrationAdjustmentEntity adjustmentEntity = new ProrationAdjustmentEntity(
                    UuidV7Generator.next(), tenant.organizationId(), sub.getId(), appliedChange.getId(),
                    sub.getPricingPlanVersionId(), targetVersion.id(),
                    sub.getCurrency(),
                    proration.oldRecurringAmount().amount(), proration.newRecurringAmount().amount(),
                    proration.periodStart(), proration.periodEnd(), proration.effectiveAt(),
                    proration.remainingDurationSeconds(), proration.totalDurationSeconds(),
                    proration.prorationFraction(), proration.unusedOldValue().amount(),
                    proration.remainingNewValue().amount(), proration.netAdjustment().amount(),
                    proration.roundingMode(), proration.tracePayload(), proration.calculatedAt(), now
            );
            prorationRepository.save(adjustmentEntity);

            UUID previousVersionId = sub.getPricingPlanVersionId();
            sub.applyPlanAndSeats(targetVersion.pricingPlanId(), targetVersion.id(), targetVersion.billingCycle(), targetSeatCount, now);
            subscriptionRepository.save(sub);

            periodRepository.findFirstBySubscriptionIdAndStatusOrderByPeriodIndexDesc(
                    sub.getId(), SubscriptionPeriodStatus.OPEN)
                    .ifPresent(period -> {
                        period.updatePlanVersion(targetVersion.id());
                        periodRepository.save(period);
                    });

            SubscriptionHistoryEventType histType = switch (changeType) {
                case PLAN_DOWNGRADE -> SubscriptionHistoryEventType.PLAN_DOWNGRADED;
                case SEAT_CHANGE -> SubscriptionHistoryEventType.SEATS_CHANGED;
                case PLAN_UPGRADE, MIGRATION -> SubscriptionHistoryEventType.PLAN_UPGRADED;
            };

            Map<String, Object> changeMeta = new LinkedHashMap<>();
            changeMeta.put("changeId", appliedChange.getId());
            changeMeta.put("netAdjustmentAmount", adjustmentEntity.getNetAdjustmentAmount());
            changeMeta.put("currency", sub.getCurrency().name());
            historyRecorder.record(
                    sub.getOrganizationId(), sub.getId(), histType,
                    sub.getStatus(), sub.getStatus(), previousVersionId, targetVersion.id(),
                    effectiveAt, tenant.actorUserId(), tenant.actorEmail(), request.reason(), changeMeta);
            historyRecorder.record(
                    sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.PRORATION_CALCULATED,
                    sub.getStatus(), sub.getStatus(), previousVersionId, targetVersion.id(),
                    effectiveAt, tenant.actorUserId(), tenant.actorEmail(), request.reason(),
                    Map.of("prorationId", adjustmentEntity.getId(), "netAdjustment", adjustmentEntity.getNetAdjustmentAmount()));

            eventPublisher.publishEvent(new SubscriptionChangedEvent(
                    sub.getId(), sub.getOrganizationId(), appliedChange.getId(), histType,
                    sub.getStatus(), sub.getStatus(), previousVersionId, targetVersion.id(), effectiveAt));
            metrics.recordPlanChange();
            metrics.recordProration();
            auditRecorder.record(new AuditEventCommand(
                    tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                    "SUBSCRIPTION_PLAN_CHANGED", "SUBSCRIPTION", sub.getId(),
                    Map.of("changeId", appliedChange.getId(), "timing", "IMMEDIATE"), clientIp));

            return SubscriptionMapper.toChangeResponse(
                    appliedChange, SubscriptionMapper.toProrationResponse(adjustmentEntity));
        } finally {
            metrics.stopTransitionTimer(sample);
        }
    }

    private SubscriptionResponse doPause(
            SubscriptionOrganizationContextResolver.AuthorizedTenant tenant,
            UUID subscriptionId,
            PauseSubscriptionRequest request,
            String clientIp
    ) {
        Timer.Sample sample = metrics.startSample();
        try {
            SubscriptionEntity sub = requireTenantSubscription(subscriptionId, tenant.organizationId());
            SubscriptionStatus fromStatus = sub.getStatus();
            SubscriptionStatus toStatus = validateTransitionWithFailureHistory(
                    sub, SubscriptionOperation.PAUSE, tenant.actorUserId(), tenant.actorEmail());

            Instant now = clockProvider.now();
            String reason = request != null ? request.reason() : null;
            sub.pause(reason, now);
            subscriptionRepository.save(sub);

            historyRecorder.record(
                    sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.PAUSED,
                    fromStatus, toStatus, sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(),
                    now, tenant.actorUserId(), tenant.actorEmail(), reason, Map.of("usageEligible", false));
            eventPublisher.publishEvent(new SubscriptionChangedEvent(
                    sub.getId(), sub.getOrganizationId(), null, SubscriptionHistoryEventType.PAUSED,
                    fromStatus, toStatus, sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(), now));
            metrics.recordPause();
            auditRecorder.record(new AuditEventCommand(
                    tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                    "SUBSCRIPTION_PAUSED", "SUBSCRIPTION", sub.getId(), Map.of(), clientIp));
            return SubscriptionMapper.toResponse(sub);
        } finally {
            metrics.stopTransitionTimer(sample);
        }
    }

    private SubscriptionResponse doResume(
            SubscriptionOrganizationContextResolver.AuthorizedTenant tenant,
            UUID subscriptionId,
            String clientIp
    ) {
        Timer.Sample sample = metrics.startSample();
        try {
            SubscriptionEntity sub = requireTenantSubscription(subscriptionId, tenant.organizationId());
            SubscriptionStatus fromStatus = sub.getStatus();
            SubscriptionStatus toStatus = validateTransitionWithFailureHistory(
                    sub, SubscriptionOperation.RESUME, tenant.actorUserId(), tenant.actorEmail());

            Instant now = clockProvider.now();
            BillingCycleAnchor anchor = new BillingCycleAnchor(sub.getAnchorDay(), sub.getAnchorTimestamp());
            Instant pStart = sub.getCurrentPeriodStart();
            Instant pEnd = sub.getCurrentPeriodEnd();

            if (pStart == null || pEnd == null || !now.isBefore(pEnd)) {
                if (pEnd != null) {
                    closeOpenPeriod(sub, pEnd);
                }
                anchor = BillingCycleAnchor.fromInstant(now);
                SubscriptionPeriodWindow fresh = periodCalculator.periodForIndex(anchor, sub.getBillingCycle(), 0);
                pStart = fresh.periodStart();
                pEnd = fresh.periodEnd();
                createOpenPeriod(sub, fresh, false, now);
            }

            sub.resume(pStart, pEnd, anchor.anchorDay(), anchor.anchorTimestamp(), now);
            subscriptionRepository.save(sub);

            historyRecorder.record(
                    sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.RESUMED,
                    fromStatus, toStatus, sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(),
                    now, tenant.actorUserId(), tenant.actorEmail(), "Subscription resumed", Map.of("usageEligible", true));
            eventPublisher.publishEvent(new SubscriptionChangedEvent(
                    sub.getId(), sub.getOrganizationId(), null, SubscriptionHistoryEventType.RESUMED,
                    fromStatus, toStatus, sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(), now));
            metrics.recordResume();
            auditRecorder.record(new AuditEventCommand(
                    tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                    "SUBSCRIPTION_RESUMED", "SUBSCRIPTION", sub.getId(), Map.of(), clientIp));
            return SubscriptionMapper.toResponse(sub);
        } finally {
            metrics.stopTransitionTimer(sample);
        }
    }

    private SubscriptionResponse doCancel(
            SubscriptionOrganizationContextResolver.AuthorizedTenant tenant,
            UUID subscriptionId,
            CancelSubscriptionRequest request,
            String clientIp
    ) {
        Timer.Sample sample = metrics.startSample();
        try {
            SubscriptionEntity sub = requireTenantSubscription(subscriptionId, tenant.organizationId());
            SubscriptionStatus fromStatus = sub.getStatus();
            Instant now = clockProvider.now();

            if (request.timing() == CancellationTiming.END_OF_PERIOD) {
                validateTransitionWithFailureHistory(
                        sub, SubscriptionOperation.CANCEL_AT_PERIOD_END, tenant.actorUserId(), tenant.actorEmail());
                if (sub.isCancelAtPeriodEnd()) {
                    historyRecorder.recordFailedOperationRequiresNew(
                            sub.getOrganizationId(), sub.getId(), fromStatus, sub.getPricingPlanVersionId(),
                            tenant.actorUserId(), tenant.actorEmail(), "CANCEL_AT_PERIOD_END",
                            "Subscription is already scheduled for end-of-period cancellation.");
                    throw new SubscriptionException(
                            SubscriptionErrorCode.INVALID_STATE_TRANSITION,
                            "Subscription is already scheduled for cancellation at period end."
                    );
                }

                sub.scheduleCancellationAtPeriodEnd(request.reason(), now);
                subscriptionRepository.save(sub);
                supersedePendingChanges(sub, now, "CANCELLED_BY_EOP_CANCELLATION_REQUEST");

                historyRecorder.record(
                        sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.CANCELLATION_REQUESTED,
                        fromStatus, sub.getStatus(), sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(),
                        sub.getCurrentPeriodEnd(), tenant.actorUserId(), tenant.actorEmail(), request.reason(),
                        Map.of("timing", "END_OF_PERIOD"));
                auditRecorder.record(new AuditEventCommand(
                        tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                        "SUBSCRIPTION_CANCELLATION_SCHEDULED", "SUBSCRIPTION", sub.getId(), Map.of(), clientIp));
                return SubscriptionMapper.toResponse(sub);
            }

            SubscriptionStatus toStatus = validateTransitionWithFailureHistory(
                    sub, SubscriptionOperation.CANCEL_IMMEDIATE, tenant.actorUserId(), tenant.actorEmail());
            sub.cancelImmediately(request.reason(), now, now);
            subscriptionRepository.save(sub);
            closeOpenPeriod(sub, now);
            supersedePendingChanges(sub, now, "CANCELLED_BY_IMMEDIATE_CANCELLATION");

            historyRecorder.record(
                    sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.CANCELLED,
                    fromStatus, toStatus, sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(),
                    now, tenant.actorUserId(), tenant.actorEmail(), request.reason(),
                    Map.of("timing", "IMMEDIATE", "usageEligible", false));
            eventPublisher.publishEvent(new SubscriptionChangedEvent(
                    sub.getId(), sub.getOrganizationId(), null, SubscriptionHistoryEventType.CANCELLED,
                    fromStatus, toStatus, sub.getPricingPlanVersionId(), sub.getPricingPlanVersionId(), now));
            metrics.recordCancellation();
            auditRecorder.record(new AuditEventCommand(
                    tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                    "SUBSCRIPTION_CANCELLED", "SUBSCRIPTION", sub.getId(), Map.of("timing", "IMMEDIATE"), clientIp));
            return SubscriptionMapper.toResponse(sub);
        } finally {
            metrics.stopTransitionTimer(sample);
        }
    }

    private PricingPlanVersionResponse validatePublishedEligiblePlanVersion(
            UUID organizationId,
            UUID planVersionId,
            com.meterflow.shared.domain.CurrencyCode requiredCurrency
    ) {
        PricingPlanVersionResponse version = planCatalogueQueryApi.findPlanVersion(organizationId, planVersionId)
                .orElseThrow(() -> new SubscriptionException(
                        SubscriptionErrorCode.PLAN_VERSION_NOT_FOUND,
                        "Pricing plan version not found in organization."
                ));
        PricingPlanResponse plan = planCatalogueQueryApi.findPlan(organizationId, version.pricingPlanId())
                .orElseThrow(() -> new SubscriptionException(
                        SubscriptionErrorCode.PLAN_VERSION_NOT_FOUND,
                        "Parent pricing plan not found in organization."
                ));
        if (plan.status() != PricingPlanStatus.ACTIVE) {
            throw new SubscriptionException(
                    SubscriptionErrorCode.PLAN_VERSION_NOT_ELIGIBLE,
                    "Parent pricing plan is archived and cannot accept subscriptions."
            );
        }
        if (version.status() != PricingPlanVersionStatus.PUBLISHED) {
            throw new SubscriptionException(
                    SubscriptionErrorCode.PLAN_VERSION_NOT_ELIGIBLE,
                    "Pricing plan version must be PUBLISHED before assigning to a subscription (current: "
                            + version.status() + ")."
            );
        }
        if (requiredCurrency != null && version.currency() != requiredCurrency) {
            throw new CurrencyMismatchException(requiredCurrency, version.currency());
        }
        return version;
    }

    private ResolvedTrialSettings resolveTrialSettings(
            UUID organizationId,
            UUID planVersionId,
            CreateSubscriptionRequest request
    ) {
        if (request.trialConfig() != null) {
            return new ResolvedTrialSettings(
                    request.trialConfig().trialDays(),
                    request.trialConfig().isAutoConvertToPaid(),
                    request.trialConfig().isUsageIncludedDuringTrial()
            );
        }
        return trialConfigRepository
                .findByOrganizationIdAndPricingPlanVersionId(organizationId, planVersionId)
                .map(cfg -> new ResolvedTrialSettings(
                        cfg.getTrialDays(), cfg.isAutoConvertToPaid(), cfg.isUsageIncludedDuringTrial()))
                .orElseThrow(() -> new SubscriptionException(
                        SubscriptionErrorCode.INVALID_TRIAL_CONFIGURATION,
                        "Trial requested but no trialConfig provided or registered on pricing plan version."
                ));
    }

    private SubscriptionStatus validateTransitionWithFailureHistory(
            SubscriptionEntity sub,
            SubscriptionOperation operation,
            UUID actorUserId,
            String actorIdentity
    ) {
        try {
            return stateMachine.validateTransition(sub.getStatus(), operation);
        } catch (SubscriptionException ex) {
            historyRecorder.recordFailedOperationRequiresNew(
                    sub.getOrganizationId(), sub.getId(), sub.getStatus(),
                    sub.getPricingPlanVersionId(), actorUserId, actorIdentity,
                    operation.name(), ex.getMessage());
            throw ex;
        }
    }

    private SubscriptionChangeType resolveChangeType(
            SubscriptionChangeType requested,
            PricingPlanVersionResponse currentVersion,
            PricingPlanVersionResponse targetVersion,
            Money oldRecurring,
            Money newRecurring
    ) {
        if (requested != null) {
            return requested;
        }
        if (currentVersion.id().equals(targetVersion.id())) {
            return SubscriptionChangeType.SEAT_CHANGE;
        }
        return newRecurring.compareTo(oldRecurring) < 0
                ? SubscriptionChangeType.PLAN_DOWNGRADE
                : SubscriptionChangeType.PLAN_UPGRADE;
    }

    private void createOpenPeriod(
            SubscriptionEntity sub,
            SubscriptionPeriodWindow window,
            boolean isTrial,
            Instant now
    ) {
        int nextIndex = periodRepository.findMaxPeriodIndex(sub.getId()) + 1;
        periodRepository.save(new SubscriptionPeriodEntity(
                UuidV7Generator.next(),
                sub.getOrganizationId(),
                sub.getId(),
                sub.getPricingPlanVersionId(),
                nextIndex,
                window.periodStart(),
                window.periodEnd(),
                window.graceEndsAt(),
                isTrial,
                SubscriptionPeriodStatus.OPEN,
                now
        ));
    }

    private void closeOpenPeriod(SubscriptionEntity sub, Instant closedAt) {
        periodRepository.findFirstBySubscriptionIdAndStatusOrderByPeriodIndexDesc(
                        sub.getId(), SubscriptionPeriodStatus.OPEN)
                .ifPresent(period -> {
                    period.closeInGrace(closedAt);
                    periodRepository.save(period);
                    eventPublisher.publishEvent(new SubscriptionPeriodClosedEvent(
                            sub.getId(), period.getId(), sub.getOrganizationId(), sub.getCustomerId(),
                            period.getPricingPlanVersionId(), period.getPeriodStart(),
                            period.getPeriodEnd(), period.getGraceEndsAt()));
                });
    }

    private void supersedePendingChanges(SubscriptionEntity sub, Instant now, String reason) {
        List<SubscriptionChangeEntity> pending = changeRepository
                .findBySubscriptionIdAndStatusOrderByCreatedAtAsc(sub.getId(), SubscriptionChangeStatus.PENDING);
        for (SubscriptionChangeEntity change : pending) {
            change.markSuperseded(now);
            changeRepository.save(change);
            historyRecorder.record(
                    sub.getOrganizationId(), sub.getId(), SubscriptionHistoryEventType.SCHEDULED_CHANGE_SUPERSEDED,
                    sub.getStatus(), sub.getStatus(), change.getFromPlanVersionId(), change.getToPlanVersionId(),
                    now, null, "SYSTEM", reason, Map.of("changeId", change.getId()));
        }
    }

    private SubscriptionEntity requireTenantSubscription(UUID subscriptionId, UUID organizationId) {
        return subscriptionRepository.findByIdAndOrganizationId(subscriptionId, organizationId)
                .orElseThrow(() -> new SubscriptionException(
                        SubscriptionErrorCode.SUBSCRIPTION_NOT_FOUND,
                        "Subscription not found."
                ));
    }

    private String sanitizeOptionalKey(String idempotencyKey) {
        return (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey.trim();
    }

    private record ResolvedTrialSettings(int trialDays, boolean autoConvert, boolean usageIncluded) {
    }

    public record PeriodAdvanceOutcome(boolean renewed, boolean cancelled, boolean changeApplied) {
    }
}
