package com.meterflow.livespend.application;

import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.invoicing.api.InvoiceQueryApi;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.livespend.api.BudgetResponse;
import com.meterflow.livespend.api.LiveSpendEstimateResponse;
import com.meterflow.livespend.api.LiveSpendQueryApi;
import com.meterflow.livespend.api.SpendBreakdownResponse;
import com.meterflow.livespend.api.SpendHistoryItemResponse;
import com.meterflow.livespend.domain.LiveSpendErrorCode;
import com.meterflow.livespend.domain.LiveSpendException;
import com.meterflow.livespend.infrastructure.persistence.CustomerBudgetJpaRepository;
import com.meterflow.livespend.infrastructure.persistence.SpendEstimateEntity;
import com.meterflow.livespend.infrastructure.persistence.SpendEstimateJpaRepository;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.subscription.api.SubscriptionPeriodResponse;
import com.meterflow.subscription.api.SubscriptionQueryApi;
import com.meterflow.subscription.api.SubscriptionResponse;
import com.meterflow.subscription.api.SubscriptionStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Orchestrates tenant-safe live spend queries, Redis read-through caching with striped stampede
 * protection, PostgreSQL fallback recalculation, rate-limited explicit refreshes, and period history.
 */
@Service
public class LiveSpendCalculationService implements LiveSpendQueryApi {

    private static final Set<SubscriptionStatus> ESTIMABLE_STATUSES = Set.of(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.TRIALING,
            SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.PAUSED
    );

    private final LiveSpendOrganizationContextResolver contextResolver;
    private final SubscriptionQueryApi subscriptionQueryApi;
    private final InvoiceQueryApi invoiceQueryApi;
    private final CustomerBudgetJpaRepository budgetRepository;
    private final SpendEstimateJpaRepository estimateRepository;
    private final LiveSpendCalculationExecutor calculationExecutor;
    private final LiveSpendCacheService cacheService;
    private final LiveSpendRefreshRateLimiter rateLimiter;
    private final AuditRecorder auditRecorder;

    public LiveSpendCalculationService(
            LiveSpendOrganizationContextResolver contextResolver,
            SubscriptionQueryApi subscriptionQueryApi,
            InvoiceQueryApi invoiceQueryApi,
            CustomerBudgetJpaRepository budgetRepository,
            SpendEstimateJpaRepository estimateRepository,
            LiveSpendCalculationExecutor calculationExecutor,
            LiveSpendCacheService cacheService,
            LiveSpendRefreshRateLimiter rateLimiter,
            AuditRecorder auditRecorder
    ) {
        this.contextResolver = contextResolver;
        this.subscriptionQueryApi = subscriptionQueryApi;
        this.invoiceQueryApi = invoiceQueryApi;
        this.budgetRepository = budgetRepository;
        this.estimateRepository = estimateRepository;
        this.calculationExecutor = calculationExecutor;
        this.cacheService = cacheService;
        this.rateLimiter = rateLimiter;
        this.auditRecorder = auditRecorder;
    }

    public LiveSpendEstimateResponse getCurrentSpend(
            String orgHeader,
            UUID customerId,
            UUID subscriptionId
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        return getCurrentSpendInternal(tenant.organizationId(), customerId, subscriptionId, false);
    }

    public SpendBreakdownResponse getSpendBreakdown(
            String orgHeader,
            UUID customerId,
            UUID subscriptionId
    ) {
        LiveSpendEstimateResponse estimate = getCurrentSpend(orgHeader, customerId, subscriptionId);
        return new SpendBreakdownResponse(
                estimate.estimate(),
                estimate.estimateDisclaimer(),
                estimate.organizationId(),
                estimate.customerId(),
                estimate.subscriptionId(),
                estimate.subscriptionPeriodId(),
                estimate.billingPeriodStart(),
                estimate.billingPeriodEnd(),
                estimate.currency(),
                estimate.estimatedRecurringCharges(),
                estimate.estimatedUsageCharges(),
                estimate.estimatedPackageCharges(),
                estimate.estimatedMinimumCommitmentImpact(),
                estimate.estimatedProrationAmount(),
                estimate.estimatedPreTaxAmount(),
                estimate.metricBreakdown(),
                estimate.lastUpdatedAt(),
                estimate.fresh(),
                estimate.cacheHit()
        );
    }

    public LiveSpendEstimateResponse refreshCurrentSpend(
            String orgHeader,
            UUID customerId,
            UUID subscriptionId,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        rateLimiter.checkAllowed(tenant.organizationId(), tenant.actorUserId());

        LiveSpendEstimateResponse refreshed = getCurrentSpendInternal(
                tenant.organizationId(), customerId, subscriptionId, true);

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.organizationId(),
                "LIVE_SPEND_REFRESHED",
                "SPEND_ESTIMATE",
                refreshed.subscriptionId(),
                Map.of(
                        "customerId", refreshed.customerId().toString(),
                        "subscriptionPeriodId", refreshed.subscriptionPeriodId().toString(),
                        "estimatedAmountDue", refreshed.estimatedAmountDue().toPlainString()
                ),
                clientIp
        ));
        return refreshed;
    }

    @Transactional(readOnly = true)
    public PagedResponse<SpendHistoryItemResponse> getSpendHistory(
            String orgHeader,
            UUID customerId,
            UUID subscriptionId,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        UUID orgId = tenant.organizationId();
        UUID targetCustomerId = resolveOptionalCustomerId(orgId, customerId, subscriptionId);

        List<SpendHistoryItemResponse> combined = new ArrayList<>();
        Map<UUID, SpendHistoryItemResponse> byPeriodId = new LinkedHashMap<>();

        if (targetCustomerId != null) {
            for (InvoiceResponse inv : invoiceQueryApi.findCustomerInvoices(orgId, targetCustomerId)) {
                if (inv.status() != InvoiceStatus.FINALIZED) {
                    continue;
                }
                if (subscriptionId != null && !subscriptionId.equals(inv.subscriptionId())) {
                    continue;
                }
                byPeriodId.put(inv.subscriptionPeriodId(), new SpendHistoryItemResponse(
                        inv.subscriptionId(),
                        inv.subscriptionPeriodId(),
                        inv.billingPeriodStart(),
                        inv.billingPeriodEnd(),
                        inv.currency(),
                        inv.pricingPlanVersionId(),
                        null,
                        0,
                        "FINALIZED_INVOICE",
                        false,
                        inv.id(),
                        inv.invoiceNumber(),
                        inv.subtotalAmount(),
                        inv.taxTotalAmount(),
                        inv.grandTotalAmount(),
                        BigDecimal.ZERO,
                        inv.grandTotalAmount(),
                        inv.finalizedAt() != null ? inv.finalizedAt() : inv.updatedAt()
                ));
            }
        }

        List<SpendEstimateEntity> estimates = targetCustomerId != null
                ? estimateRepository.findByOrganizationIdAndCustomerIdOrderByBillingPeriodStartDescLastCalculatedAtDesc(orgId, targetCustomerId)
                : estimateRepository.searchHistory(orgId, null, subscriptionId,
                        org.springframework.data.domain.PageRequest.of(0, 200)).getContent();

        for (SpendEstimateEntity est : estimates) {
            if (subscriptionId != null && !subscriptionId.equals(est.getSubscriptionId())) {
                continue;
            }
            if (!byPeriodId.containsKey(est.getSubscriptionPeriodId())) {
                byPeriodId.put(est.getSubscriptionPeriodId(), new SpendHistoryItemResponse(
                        est.getSubscriptionId(),
                        est.getSubscriptionPeriodId(),
                        est.getBillingPeriodStart(),
                        est.getBillingPeriodEnd(),
                        est.getCurrency(),
                        est.getPricingPlanVersionId(),
                        est.getPlanCode(),
                        est.getVersionNumber(),
                        "LIVE_ESTIMATE_SNAPSHOT",
                        true,
                        null,
                        null,
                        est.getEstimatedPreTaxAmount(),
                        est.getEstimatedTaxAmount(),
                        est.getEstimatedTotalBeforeCredits(),
                        est.getEligibleCreditBalance(),
                        est.getEstimatedAmountDue(),
                        est.getLastCalculatedAt()
                ));
            }
        }

        combined.addAll(byPeriodId.values());
        combined.sort(Comparator.comparing(SpendHistoryItemResponse::billingPeriodStart).reversed()
                .thenComparing(SpendHistoryItemResponse::recordedAt).reversed());

        int normalizedPage = Math.max(0, page);
        int normalizedSize = Math.min(Math.max(1, size), 100);
        int fromIdx = Math.min(normalizedPage * normalizedSize, combined.size());
        int toIdx = Math.min(fromIdx + normalizedSize, combined.size());
        List<SpendHistoryItemResponse> slice = combined.subList(fromIdx, toIdx);
        int totalPages = normalizedSize == 0 ? 1 : (int) Math.ceil((double) combined.size() / normalizedSize);

        return new PagedResponse<>(
                slice,
                new PagedResponse.PageMetadata(
                        normalizedPage,
                        normalizedSize,
                        combined.size(),
                        totalPages,
                        normalizedPage + 1 < totalPages,
                        normalizedPage > 0
                )
        );
    }

    @Override
    public LiveSpendEstimateResponse getCurrentSpend(UUID organizationId, UUID customerId, UUID subscriptionId) {
        return getCurrentSpendInternal(organizationId, customerId, subscriptionId, false);
    }

    @Override
    @Transactional(readOnly = true)
    public List<BudgetResponse> findCustomerActiveBudgets(UUID organizationId, UUID customerId) {
        return budgetRepository
                .findByOrganizationIdAndCustomerIdAndActiveTrueOrderByCreatedAtAscIdAsc(organizationId, customerId)
                .stream()
                .map(LiveSpendMapper::toBudgetResponse)
                .toList();
    }

    public LiveSpendEstimateResponse recalculateCustomerSubscription(
            UUID organizationId,
            UUID customerId,
            UUID subscriptionId
    ) {
        return getCurrentSpendInternal(organizationId, customerId, subscriptionId, true);
    }

    private LiveSpendEstimateResponse getCurrentSpendInternal(
            UUID organizationId,
            UUID customerId,
            UUID subscriptionId,
            boolean forceRecalculate
    ) {
        SubscriptionResponse sub = resolveTargetSubscription(organizationId, customerId, subscriptionId);
        SubscriptionPeriodResponse period = subscriptionQueryApi.findOpenPeriod(organizationId, sub.id())
                .orElseThrow(() -> new LiveSpendException(
                        LiveSpendErrorCode.ESTIMATE_NOT_AVAILABLE,
                        "No open billing period exists for subscription " + sub.id() + "."
                ));

        if (!forceRecalculate) {
            Optional<LiveSpendEstimateResponse> cached = cacheService.getFresh(
                    organizationId, sub.customerId(), sub.id(), period.id());
            if (cached.isPresent()) {
                return cached.get();
            }
        }

        ReentrantLock lock = cacheService.lockFor(organizationId, sub.customerId(), sub.id(), period.id());
        lock.lock();
        try {
            if (!forceRecalculate) {
                Optional<LiveSpendEstimateResponse> cachedAfterLock = cacheService.getFresh(
                        organizationId, sub.customerId(), sub.id(), period.id());
                if (cachedAfterLock.isPresent()) {
                    return cachedAfterLock.get();
                }
            }
            return calculationExecutor.getOrComputeFromPostgres(sub, period, forceRecalculate);
        } finally {
            lock.unlock();
        }
    }

    private SubscriptionResponse resolveTargetSubscription(
            UUID organizationId,
            UUID customerId,
            UUID subscriptionId
    ) {
        if (subscriptionId != null) {
            SubscriptionResponse sub = subscriptionQueryApi.findSubscription(organizationId, subscriptionId)
                    .orElseThrow(() -> new LiveSpendException(
                            LiveSpendErrorCode.SUBSCRIPTION_NOT_FOUND,
                            "Subscription not found in organization."
                    ));
            if (customerId != null && !sub.customerId().equals(customerId)) {
                throw new LiveSpendException(
                        LiveSpendErrorCode.SUBSCRIPTION_NOT_FOUND,
                        "Subscription does not belong to specified customer."
                );
            }
            if (!ESTIMABLE_STATUSES.contains(sub.status())) {
                throw new LiveSpendException(
                        LiveSpendErrorCode.ESTIMATE_NOT_AVAILABLE,
                        "Subscription status " + sub.status() + " does not support live spend estimation."
                );
            }
            return sub;
        }

        List<SubscriptionResponse> candidates = subscriptionQueryApi.findCustomerSubscriptions(organizationId, customerId)
                .stream()
                .filter(s -> ESTIMABLE_STATUSES.contains(s.status()))
                .toList();

        if (candidates.isEmpty()) {
            throw new LiveSpendException(
                    LiveSpendErrorCode.NO_ACTIVE_SUBSCRIPTION,
                    "No active or trialing subscription found."
            );
        }

        if (customerId == null) {
            long distinctCustomers = candidates.stream().map(SubscriptionResponse::customerId).distinct().count();
            if (distinctCustomers > 1) {
                throw new LiveSpendException(
                        LiveSpendErrorCode.CUSTOMER_AMBIGUOUS,
                        "Multiple customers hold active subscriptions in organization; specify customerId or subscriptionId."
                );
            }
        }

        return candidates.stream()
                .filter(s -> s.status() == SubscriptionStatus.ACTIVE)
                .findFirst()
                .or(() -> candidates.stream().filter(s -> s.status() == SubscriptionStatus.TRIALING).findFirst())
                .orElse(candidates.get(0));
    }

    private UUID resolveOptionalCustomerId(UUID organizationId, UUID customerId, UUID subscriptionId) {
        if (customerId != null) {
            return customerId;
        }
        if (subscriptionId != null) {
            return subscriptionQueryApi.findSubscription(organizationId, subscriptionId)
                    .orElseThrow(() -> new LiveSpendException(
                            LiveSpendErrorCode.SUBSCRIPTION_NOT_FOUND,
                            "Subscription not found in organization."
                    ))
                    .customerId();
        }
        List<SubscriptionResponse> subs = subscriptionQueryApi.findCustomerSubscriptions(organizationId, null);
        List<UUID> customerIds = subs.stream().map(SubscriptionResponse::customerId).distinct().toList();
        if (customerIds.size() == 1) {
            return customerIds.get(0);
        }
        return null;
    }
}
