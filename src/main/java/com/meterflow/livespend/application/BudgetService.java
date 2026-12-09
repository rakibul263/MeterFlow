package com.meterflow.livespend.application;

import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.livespend.api.AlertDeliveryStatus;
import com.meterflow.livespend.api.BudgetAlertResponse;
import com.meterflow.livespend.api.BudgetConsumptionSummaryResponse;
import com.meterflow.livespend.api.BudgetPeriodType;
import com.meterflow.livespend.api.BudgetResponse;
import com.meterflow.livespend.api.BudgetScope;
import com.meterflow.livespend.api.BudgetStatus;
import com.meterflow.livespend.api.BudgetUpdatedEvent;
import com.meterflow.livespend.api.CreateBudgetRequest;
import com.meterflow.livespend.api.UpdateBudgetRequest;
import com.meterflow.livespend.domain.BudgetThresholdCalculator;
import com.meterflow.livespend.domain.LiveSpendErrorCode;
import com.meterflow.livespend.domain.LiveSpendException;
import com.meterflow.livespend.infrastructure.persistence.BudgetThresholdAlertEntity;
import com.meterflow.livespend.infrastructure.persistence.BudgetThresholdAlertJpaRepository;
import com.meterflow.livespend.infrastructure.persistence.CustomerBudgetEntity;
import com.meterflow.livespend.infrastructure.persistence.CustomerBudgetJpaRepository;
import com.meterflow.livespend.infrastructure.persistence.SpendEstimateEntity;
import com.meterflow.livespend.infrastructure.persistence.SpendEstimateJpaRepository;
import com.meterflow.metering.api.MetricCatalogueApi;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CommandIdempotencyApi;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.domain.Money;
import com.meterflow.subscription.api.SubscriptionQueryApi;
import com.meterflow.subscription.api.SubscriptionResponse;
import com.meterflow.subscription.api.SubscriptionStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Manages tenant-safe customer budget CRUD, scope/currency validation, soft deactivation,
 * budget consumption inspection, and historical threshold alert queries.
 */
@Service
public class BudgetService {

    private static final Set<SubscriptionStatus> RELEVANT_STATUSES = Set.of(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.TRIALING,
            SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.PAUSED
    );

    private final CustomerBudgetJpaRepository budgetRepository;
    private final BudgetThresholdAlertJpaRepository alertRepository;
    private final SpendEstimateJpaRepository estimateRepository;
    private final SubscriptionQueryApi subscriptionQueryApi;
    private final MetricCatalogueApi metricCatalogueApi;
    private final BudgetThresholdCalculator thresholdCalculator;
    private final BudgetThresholdEvaluationService evaluationService;
    private final LiveSpendCalculationService liveSpendCalculationService;
    private final LiveSpendOrganizationContextResolver contextResolver;
    private final CommandIdempotencyApi commandIdempotencyApi;
    private final AuditRecorder auditRecorder;
    private final ApplicationEventPublisher eventPublisher;
    private final ClockProvider clockProvider;
    private final MeterFlowLiveSpendProperties properties;

    public BudgetService(
            CustomerBudgetJpaRepository budgetRepository,
            BudgetThresholdAlertJpaRepository alertRepository,
            SpendEstimateJpaRepository estimateRepository,
            SubscriptionQueryApi subscriptionQueryApi,
            MetricCatalogueApi metricCatalogueApi,
            BudgetThresholdCalculator thresholdCalculator,
            BudgetThresholdEvaluationService evaluationService,
            LiveSpendCalculationService liveSpendCalculationService,
            LiveSpendOrganizationContextResolver contextResolver,
            CommandIdempotencyApi commandIdempotencyApi,
            AuditRecorder auditRecorder,
            ApplicationEventPublisher eventPublisher,
            ClockProvider clockProvider,
            MeterFlowLiveSpendProperties properties
    ) {
        this.budgetRepository = budgetRepository;
        this.alertRepository = alertRepository;
        this.estimateRepository = estimateRepository;
        this.subscriptionQueryApi = subscriptionQueryApi;
        this.metricCatalogueApi = metricCatalogueApi;
        this.thresholdCalculator = thresholdCalculator;
        this.evaluationService = evaluationService;
        this.liveSpendCalculationService = liveSpendCalculationService;
        this.contextResolver = contextResolver;
        this.commandIdempotencyApi = commandIdempotencyApi;
        this.auditRecorder = auditRecorder;
        this.eventPublisher = eventPublisher;
        this.clockProvider = clockProvider;
        this.properties = properties;
    }

    @Transactional
    public BudgetResponse createBudget(
            String orgHeader,
            String idempotencyKey,
            CreateBudgetRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);

        return commandIdempotencyApi.execute(
                "BUDGET_CREATE:" + request.customerId(),
                tenant.organizationId(),
                idempotencyKey,
                request,
                201,
                BudgetResponse.class,
                properties.idempotencyTtl(),
                () -> createBudgetInternal(
                        tenant.organizationId(),
                        tenant.actorUserId(),
                        tenant.actorRole(),
                        sanitizeKey(idempotencyKey),
                        request,
                        clientIp
                )
        ).response();
    }

    private BudgetResponse createBudgetInternal(
            UUID orgId,
            UUID actorUserId,
            String actorRole,
            String sanitizedKey,
            CreateBudgetRequest request,
            String clientIp
    ) {
        if (request.budgetAmount() == null || request.budgetAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new LiveSpendException(
                    LiveSpendErrorCode.INVALID_BUDGET_CONFIGURATION,
                    "Budget amount must be strictly greater than zero."
            );
        }

        Money normalizedAmount = Money.of(request.budgetAmount(), request.currency());
        if (normalizedAmount.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new LiveSpendException(
                    LiveSpendErrorCode.INVALID_BUDGET_CONFIGURATION,
                    "Budget amount must round to a value strictly greater than zero."
            );
        }
        List<Integer> normalizedThresholds = thresholdCalculator.normalizeThresholds(request.thresholds());

        BudgetScope scope;
        if (request.metricId() != null) {
            scope = BudgetScope.METRIC;
            metricCatalogueApi.findByOrganizationAndId(orgId, request.metricId())
                    .orElseThrow(() -> new LiveSpendException(
                            LiveSpendErrorCode.METRIC_NOT_FOUND,
                            "Referenced billable metric not found in organization."
                    ));
        } else if (request.subscriptionId() != null) {
            scope = BudgetScope.SUBSCRIPTION;
        } else {
            scope = BudgetScope.CUSTOMER;
        }

        if (request.subscriptionId() != null) {
            SubscriptionResponse sub = subscriptionQueryApi.findSubscription(orgId, request.subscriptionId())
                    .orElseThrow(() -> new LiveSpendException(
                            LiveSpendErrorCode.SUBSCRIPTION_NOT_FOUND,
                            "Subscription not found in organization."
                    ));
            if (!sub.customerId().equals(request.customerId())) {
                throw new LiveSpendException(
                        LiveSpendErrorCode.SUBSCRIPTION_NOT_FOUND,
                        "Subscription does not belong to customer " + request.customerId() + "."
                );
            }
            if (sub.currency() != request.currency()) {
                throw new LiveSpendException(
                        LiveSpendErrorCode.CURRENCY_MISMATCH,
                        "Budget currency " + request.currency() + " must match subscription currency " + sub.currency()
                );
            }
        } else {
            List<SubscriptionResponse> customerSubs = subscriptionQueryApi
                    .findCustomerSubscriptions(orgId, request.customerId())
                    .stream()
                    .filter(s -> RELEVANT_STATUSES.contains(s.status()))
                    .toList();
            if (!customerSubs.isEmpty() && customerSubs.stream().noneMatch(s -> s.currency() == request.currency())) {
                throw new LiveSpendException(
                        LiveSpendErrorCode.CURRENCY_MISMATCH,
                        "Budget currency " + request.currency() + " does not match any active subscription currency for customer."
                );
            }
        }

        BudgetPeriodType periodType = request.periodType() != null
                ? request.periodType()
                : BudgetPeriodType.BILLING_PERIOD;

        Instant now = clockProvider.now();
        CustomerBudgetEntity entity = new CustomerBudgetEntity(
                UuidV7Generator.next(),
                orgId,
                request.customerId(),
                request.subscriptionId(),
                request.metricId(),
                scope,
                request.name().trim(),
                normalizedAmount.amount(),
                request.currency(),
                periodType,
                normalizedThresholds,
                sanitizedKey,
                now
        );
        budgetRepository.saveAndFlush(entity);

        auditRecorder.record(new AuditEventCommand(
                actorUserId,
                actorRole,
                orgId,
                "CUSTOMER_BUDGET_CREATED",
                "CUSTOMER_BUDGET",
                entity.getId(),
                Map.of(
                        "customerId", entity.getCustomerId().toString(),
                        "scope", entity.getScope().name(),
                        "budgetAmount", entity.getBudgetAmount().toPlainString(),
                        "currency", entity.getCurrency().name()
                ),
                clientIp
        ));

        eventPublisher.publishEvent(new BudgetUpdatedEvent(
                orgId, entity.getCustomerId(), entity.getId(), entity.getSubscriptionId(), now));

        return LiveSpendMapper.toBudgetResponse(entity);
    }

    @Transactional(readOnly = true)
    public PagedResponse<BudgetResponse> listBudgets(
            String orgHeader,
            UUID customerId,
            UUID subscriptionId,
            UUID metricId,
            BudgetScope scope,
            BudgetStatus status,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<CustomerBudgetEntity> rows = budgetRepository.searchBudgets(
                tenant.organizationId(), customerId, subscriptionId, metricId, scope, status, pageable);
        return PagedResponse.from(rows.map(LiveSpendMapper::toBudgetResponse));
    }

    @Transactional(readOnly = true)
    public BudgetResponse getBudget(String orgHeader, UUID budgetId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        CustomerBudgetEntity entity = requireTenantBudget(budgetId, tenant.organizationId());
        return LiveSpendMapper.toBudgetResponse(entity);
    }

    @Transactional
    public BudgetResponse updateBudget(
            String orgHeader,
            UUID budgetId,
            UpdateBudgetRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        CustomerBudgetEntity entity = requireTenantBudget(budgetId, tenant.organizationId());

        if (request.budgetAmount() != null && request.budgetAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new LiveSpendException(
                    LiveSpendErrorCode.INVALID_BUDGET_CONFIGURATION,
                    "Budget amount must be strictly greater than zero."
            );
        }

        BigDecimal normalizedAmount = null;
        if (request.budgetAmount() != null) {
            Money parsed = Money.of(request.budgetAmount(), entity.getCurrency());
            if (parsed.amount().compareTo(BigDecimal.ZERO) <= 0) {
                throw new LiveSpendException(
                        LiveSpendErrorCode.INVALID_BUDGET_CONFIGURATION,
                        "Budget amount must round to a value strictly greater than zero."
                );
            }
            normalizedAmount = parsed.amount();
        }
        List<Integer> normalizedThresholds = request.thresholds() != null
                ? thresholdCalculator.normalizeThresholds(request.thresholds())
                : null;

        Instant now = clockProvider.now();
        entity.updateConfiguration(request.name(), normalizedAmount, normalizedThresholds, request.active(), now);
        budgetRepository.saveAndFlush(entity);

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.organizationId(),
                "CUSTOMER_BUDGET_UPDATED",
                "CUSTOMER_BUDGET",
                entity.getId(),
                Map.of(
                        "budgetAmount", entity.getBudgetAmount().toPlainString(),
                        "status", entity.getStatus().name()
                ),
                clientIp
        ));

        eventPublisher.publishEvent(new BudgetUpdatedEvent(
                tenant.organizationId(), entity.getCustomerId(), entity.getId(), entity.getSubscriptionId(), now));

        return LiveSpendMapper.toBudgetResponse(entity);
    }

    @Transactional
    public BudgetResponse deactivateBudget(String orgHeader, UUID budgetId, String clientIp) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        CustomerBudgetEntity entity = requireTenantBudget(budgetId, tenant.organizationId());
        Instant now = clockProvider.now();
        entity.deactivate(now);
        budgetRepository.saveAndFlush(entity);

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.organizationId(),
                "CUSTOMER_BUDGET_DEACTIVATED",
                "CUSTOMER_BUDGET",
                entity.getId(),
                Map.of("customerId", entity.getCustomerId().toString()),
                clientIp
        ));

        eventPublisher.publishEvent(new BudgetUpdatedEvent(
                tenant.organizationId(), entity.getCustomerId(), entity.getId(), entity.getSubscriptionId(), now));

        return LiveSpendMapper.toBudgetResponse(entity);
    }

    @Transactional
    public BudgetConsumptionSummaryResponse getBudgetConsumption(String orgHeader, UUID budgetId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        CustomerBudgetEntity entity = requireTenantBudget(budgetId, tenant.organizationId());

        if (entity.isActive()) {
            try {
                liveSpendCalculationService.getCurrentSpend(
                        tenant.organizationId(), entity.getCustomerId(), entity.getSubscriptionId());
            } catch (LiveSpendException ex) {
                if (ex.getErrorCode() != LiveSpendErrorCode.NO_ACTIVE_SUBSCRIPTION
                        && ex.getErrorCode() != LiveSpendErrorCode.ESTIMATE_NOT_AVAILABLE) {
                    throw ex;
                }
            }
        }

        List<SpendEstimateEntity> estimates = estimateRepository
                .findByOrganizationIdAndCustomerIdOrderByBillingPeriodStartDescLastCalculatedAtDesc(
                        tenant.organizationId(), entity.getCustomerId());
        return evaluationService.evaluateSingleBudget(entity, estimates, clockProvider.now(), entity.isActive());
    }

    @Transactional(readOnly = true)
    public PagedResponse<BudgetAlertResponse> listBudgetAlerts(
            String orgHeader,
            UUID budgetId,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        requireTenantBudget(budgetId, tenant.organizationId());
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<BudgetThresholdAlertEntity> rows = alertRepository
                .findByOrganizationIdAndBudgetIdOrderByTriggeredAtDescThresholdPercentDesc(
                        tenant.organizationId(), budgetId, pageable);
        return PagedResponse.from(rows.map(LiveSpendMapper::toAlertResponse));
    }

    @Transactional(readOnly = true)
    public PagedResponse<BudgetAlertResponse> searchAlerts(
            String orgHeader,
            UUID customerId,
            UUID budgetId,
            AlertDeliveryStatus status,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<BudgetThresholdAlertEntity> rows = alertRepository.searchAlerts(
                tenant.organizationId(), customerId, budgetId, status, pageable);
        return PagedResponse.from(rows.map(LiveSpendMapper::toAlertResponse));
    }

    private CustomerBudgetEntity requireTenantBudget(UUID budgetId, UUID organizationId) {
        return budgetRepository.findByIdAndOrganizationId(budgetId, organizationId)
                .orElseThrow(() -> new LiveSpendException(
                        LiveSpendErrorCode.BUDGET_NOT_FOUND,
                        "Customer budget not found."
                ));
    }

    private String sanitizeKey(String key) {
        return (key == null || key.isBlank()) ? null : key.trim();
    }
}
