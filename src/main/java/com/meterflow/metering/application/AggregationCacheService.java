package com.meterflow.metering.application;

import com.meterflow.metering.api.UsageAggregationResponse;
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
 * Optional derived Redis cache for aggregation reads.
 * PostgreSQL always remains authoritative; cache entries are tenant-prefixed, TTL-bounded,
 * evicted post-commit on writes, and fail open on Redis errors.
 */
@Service
public class AggregationCacheService {

    private static final Logger log = LoggerFactory.getLogger(AggregationCacheService.class);

    private final MeterFlowAggregationProperties properties;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;

    public AggregationCacheService(
            MeterFlowAggregationProperties properties,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.redisTemplateProvider = redisTemplateProvider;
        this.objectMapper = objectMapper;
    }

    public Optional<UsageAggregationResponse> get(UUID organizationId, UUID aggregationId) {
        if (!properties.cacheEnabled()) {
            return Optional.empty();
        }
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return Optional.empty();
        }
        try {
            String raw = redis.opsForValue().get(cacheKey(organizationId, aggregationId));
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(raw, UsageAggregationResponse.class));
        } catch (Exception ex) {
            log.warn("Aggregation cache read failed orgId={} aggId={}", organizationId, aggregationId);
            return Optional.empty();
        }
    }

    public void put(UsageAggregationResponse response) {
        if (!properties.cacheEnabled() || response == null) {
            return;
        }
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(response);
            redis.opsForValue().set(cacheKey(response.organizationId(), response.id()), json, properties.cacheTtl());
        } catch (Exception ex) {
            log.warn("Aggregation cache write failed orgId={} aggId={}", response.organizationId(), response.id());
        }
    }

    public void evictAfterCommit(UUID organizationId, UUID aggregationId) {
        if (!properties.cacheEnabled()) {
            return;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evictNow(organizationId, aggregationId);
                }
            });
        } else {
            evictNow(organizationId, aggregationId);
        }
    }

    public void evictNow(UUID organizationId, UUID aggregationId) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        try {
            redis.delete(cacheKey(organizationId, aggregationId));
        } catch (Exception ex) {
            log.warn("Aggregation cache eviction failed orgId={} aggId={}", organizationId, aggregationId);
        }
    }

    static String cacheKey(UUID organizationId, UUID aggregationId) {
        return "meterflow:agg:v1:" + organizationId + ":" + aggregationId;
    }
}
