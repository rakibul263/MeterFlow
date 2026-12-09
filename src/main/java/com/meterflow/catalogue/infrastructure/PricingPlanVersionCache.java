package com.meterflow.catalogue.infrastructure;

import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.catalogue.application.MeterFlowPricingProperties;
import com.meterflow.catalogue.domain.PricingPlanVersionModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;
import java.util.UUID;

/**
 * Tenant-prefixed fail-open Redis cache for immutable {@code PUBLISHED} plan versions.
 * PostgreSQL remains authoritative and draft versions are never cached.
 */
@Service
public class PricingPlanVersionCache {

    private static final Logger log = LoggerFactory.getLogger(PricingPlanVersionCache.class);

    private final MeterFlowPricingProperties properties;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;

    public PricingPlanVersionCache(
            MeterFlowPricingProperties properties,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.redisTemplateProvider = redisTemplateProvider;
        this.objectMapper = objectMapper;
    }

    public Optional<PricingPlanVersionModel> getPublished(UUID organizationId, UUID versionId) {
        if (!properties.cacheEnabled()) {
            return Optional.empty();
        }
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return Optional.empty();
        }
        try {
            String raw = redis.opsForValue().get(cacheKey(organizationId, versionId));
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            PricingPlanVersionModel model = objectMapper.readValue(raw, PricingPlanVersionModel.class);
            if (!model.organizationId().equals(organizationId)
                    || model.status() != PricingPlanVersionStatus.PUBLISHED) {
                return Optional.empty();
            }
            return Optional.of(model);
        } catch (Exception ex) {
            log.warn("Pricing plan cache read failed orgId={} versionId={}", organizationId, versionId);
            return Optional.empty();
        }
    }

    public void putIfPublished(PricingPlanVersionModel model) {
        if (!properties.cacheEnabled()
                || model == null
                || model.status() != PricingPlanVersionStatus.PUBLISHED) {
            return;
        }
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(model);
            redis.opsForValue().set(cacheKey(model.organizationId(), model.id()), json, properties.cacheTtl());
        } catch (Exception ex) {
            log.warn("Pricing plan cache write failed orgId={} versionId={}", model.organizationId(), model.id());
        }
    }

    public void evictAfterCommit(UUID organizationId, UUID versionId) {
        if (!properties.cacheEnabled()) {
            return;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evictNow(organizationId, versionId);
                }
            });
        } else {
            evictNow(organizationId, versionId);
        }
    }

    private void evictNow(UUID organizationId, UUID versionId) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        try {
            redis.delete(cacheKey(organizationId, versionId));
        } catch (Exception ex) {
            log.warn("Pricing plan cache eviction failed orgId={} versionId={}", organizationId, versionId);
        }
    }

    public static String cacheKey(UUID organizationId, UUID versionId) {
        return "meterflow:pricing:plan-version:v1:" + organizationId + ":" + versionId;
    }
}
