package com.meterflow.livespend.application;

import com.meterflow.livespend.api.EstimateFreshnessStatus;
import com.meterflow.livespend.api.LiveSpendEstimateResponse;
import com.meterflow.livespend.domain.SpendFreshnessEvaluator;
import com.meterflow.shared.api.ClockProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Tenant-isolated derived Redis cache for live spend estimates with fail-open fallback,
 * strict freshness checking, post-commit eviction, and striped per-key stampede protection.
 */
@Service
public class LiveSpendCacheService {

    private static final Logger log = LoggerFactory.getLogger(LiveSpendCacheService.class);
    private static final int LOCK_STRIPES = 256;

    private final MeterFlowLiveSpendProperties properties;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final SpendFreshnessEvaluator freshnessEvaluator;
    private final ClockProvider clockProvider;
    private final LiveSpendMetrics metrics;
    private final ReentrantLock[] stripeLocks;

    public LiveSpendCacheService(
            MeterFlowLiveSpendProperties properties,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper,
            SpendFreshnessEvaluator freshnessEvaluator,
            ClockProvider clockProvider,
            LiveSpendMetrics metrics
    ) {
        this.properties = properties;
        this.redisTemplateProvider = redisTemplateProvider;
        this.objectMapper = objectMapper;
        this.freshnessEvaluator = freshnessEvaluator;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
        this.stripeLocks = new ReentrantLock[LOCK_STRIPES];
        for (int i = 0; i < LOCK_STRIPES; i++) {
            stripeLocks[i] = new ReentrantLock();
        }
    }

    public ReentrantLock lockFor(UUID organizationId, UUID customerId, UUID subscriptionId, UUID periodId) {
        String key = cacheKey(organizationId, customerId, subscriptionId, periodId);
        int stripe = Math.floorMod(key.hashCode(), LOCK_STRIPES);
        return stripeLocks[stripe];
    }

    public Optional<LiveSpendEstimateResponse> getFresh(
            UUID organizationId,
            UUID customerId,
            UUID subscriptionId,
            UUID periodId
    ) {
        if (!properties.cacheEnabled()) {
            metrics.recordCacheMiss();
            return Optional.empty();
        }
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            metrics.recordCacheMiss();
            return Optional.empty();
        }

        String key = cacheKey(organizationId, customerId, subscriptionId, periodId);
        try {
            String raw = redis.opsForValue().get(key);
            if (raw == null || raw.isBlank()) {
                metrics.recordCacheMiss();
                return Optional.empty();
            }

            LiveSpendEstimateResponse cached = objectMapper.readValue(raw, LiveSpendEstimateResponse.class);
            if (!organizationId.equals(cached.organizationId()) || !customerId.equals(cached.customerId())) {
                // Defensive tenant isolation verification on cached JSON payload
                evictNow(organizationId, customerId, subscriptionId, periodId);
                metrics.recordCacheMiss();
                return Optional.empty();
            }

            Instant now = clockProvider.now();
            EstimateFreshnessStatus status = freshnessEvaluator.status(
                    false, cached.lastUpdatedAt(), now, properties.maxStaleAge());
            if (status != EstimateFreshnessStatus.FRESH) {
                metrics.recordCacheStale();
                evictNow(organizationId, customerId, subscriptionId, periodId);
                return Optional.empty();
            }

            metrics.recordCacheHit();
            return Optional.of(new LiveSpendEstimateResponse(
                    cached.estimate(),
                    cached.estimateDisclaimer(),
                    cached.organizationId(),
                    cached.customerId(),
                    cached.subscriptionId(),
                    cached.subscriptionPeriodId(),
                    cached.subscriptionStatus(),
                    cached.billingPeriodStart(),
                    cached.billingPeriodEnd(),
                    cached.currency(),
                    cached.pricingPlanId(),
                    cached.pricingPlanVersionId(),
                    cached.planCode(),
                    cached.planName(),
                    cached.versionNumber(),
                    cached.estimatedRecurringCharges(),
                    cached.estimatedUsageCharges(),
                    cached.estimatedPackageCharges(),
                    cached.estimatedMinimumCommitmentImpact(),
                    cached.estimatedProrationAmount(),
                    cached.estimatedPreTaxAmount(),
                    cached.taxDetermined(),
                    cached.estimatedTaxAmount(),
                    cached.taxDeterminationNote(),
                    cached.estimatedTaxLines(),
                    cached.estimatedTotalBeforeCredits(),
                    cached.eligibleCreditBalance(),
                    cached.estimatedCreditOffset(),
                    cached.estimatedAmountDue(),
                    cached.budgetLimit(),
                    cached.budgetConsumed(),
                    cached.remainingBudget(),
                    cached.budgetConsumptionPercentage(),
                    cached.budgets(),
                    cached.metricBreakdown(),
                    cached.lastUpdatedAt(),
                    true,
                    true,
                    EstimateFreshnessStatus.FRESH,
                    "REDIS"
            ));
        } catch (Exception ex) {
            log.warn("Live spend Redis read failed orgId={} subId={}: {}",
                    organizationId, subscriptionId, ex.getMessage());
            metrics.recordCacheMiss();
            return Optional.empty();
        }
    }

    public void putAfterCommit(LiveSpendEstimateResponse response) {
        if (!properties.cacheEnabled() || response == null) {
            return;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    putNow(response);
                }
            });
        } else {
            putNow(response);
        }
    }

    public void putNow(LiveSpendEstimateResponse response) {
        if (!properties.cacheEnabled() || response == null) {
            return;
        }
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        String key = cacheKey(
                response.organizationId(),
                response.customerId(),
                response.subscriptionId(),
                response.subscriptionPeriodId()
        );
        try {
            String json = objectMapper.writeValueAsString(response);
            redis.opsForValue().set(key, json, properties.cacheTtl());
        } catch (Exception ex) {
            log.warn("Live spend Redis write failed orgId={} subId={}: {}",
                    response.organizationId(), response.subscriptionId(), ex.getMessage());
        }
    }

    public void evictAfterCommit(UUID organizationId, UUID customerId, UUID subscriptionId, UUID periodId) {
        if (!properties.cacheEnabled()) {
            return;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evictNow(organizationId, customerId, subscriptionId, periodId);
                }
            });
        } else {
            evictNow(organizationId, customerId, subscriptionId, periodId);
        }
    }

    public void evictNow(UUID organizationId, UUID customerId, UUID subscriptionId, UUID periodId) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        try {
            redis.delete(cacheKey(organizationId, customerId, subscriptionId, periodId));
        } catch (Exception ex) {
            log.warn("Live spend Redis eviction failed orgId={} subId={}: {}",
                    organizationId, subscriptionId, ex.getMessage());
        }
    }

    public static String cacheKey(UUID organizationId, UUID customerId, UUID subscriptionId, UUID periodId) {
        return "meterflow:live-spend:" + organizationId + ":" + customerId + ":" + subscriptionId + ":" + periodId;
    }
}
