package com.meterflow.livespend.application;

import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.exception.RateLimitExceededException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Protects {@code POST /api/v1/customer/spend/refresh} against expensive recalculation abuse
 * using atomic Redis fixed-window limits with a bounded in-JVM fallback if Redis is temporarily unavailable.
 */
@Service
public class LiveSpendRefreshRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(LiveSpendRefreshRateLimiter.class);
    private static final int MAX_LOCAL_BUCKETS = 4096;

    private static final DefaultRedisScript<Long> INCREMENT_SCRIPT = new DefaultRedisScript<>(
            "local count = redis.call('INCR', KEYS[1]) " +
            "if count == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end " +
            "return count",
            Long.class
    );

    private final MeterFlowLiveSpendProperties properties;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ClockProvider clockProvider;
    private final ConcurrentHashMap<String, LocalWindowBucket> localFallbackBuckets = new ConcurrentHashMap<>();

    public LiveSpendRefreshRateLimiter(
            MeterFlowLiveSpendProperties properties,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ClockProvider clockProvider
    ) {
        this.properties = properties;
        this.redisTemplateProvider = redisTemplateProvider;
        this.clockProvider = clockProvider;
    }

    public void checkAllowed(UUID organizationId, UUID actorUserId) {
        if (!properties.manualRefreshRateLimitEnabled()) {
            return;
        }
        String keySuffix = organizationId + ":" + (actorUserId != null ? actorUserId : "system");
        String redisKey = "meterflow:ratelimit:spend-refresh:" + keySuffix;
        long windowMillis = Math.max(1000L, properties.manualRefreshWindow().toMillis());
        long retryAfterSec = Math.max(1L, properties.manualRefreshWindow().toSeconds());

        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis != null) {
            try {
                Long count = redis.execute(INCREMENT_SCRIPT, List.of(redisKey), String.valueOf(windowMillis));
                if (count != null && count > properties.manualRefreshMaxRequests()) {
                    throw new RateLimitExceededException(
                            retryAfterSec,
                            "Live spend refresh rate limit exceeded. Please wait before requesting another recalculation."
                    );
                }
                return;
            } catch (RateLimitExceededException ex) {
                throw ex;
            } catch (Exception ex) {
                log.warn("Redis unavailable for spend refresh rate limiter; using bounded JVM fallback: {}", ex.getMessage());
            }
        }

        if (localFallbackBuckets.size() > MAX_LOCAL_BUCKETS) {
            localFallbackBuckets.clear();
        }
        Instant now = clockProvider.now();
        LocalWindowBucket bucket = localFallbackBuckets.compute(keySuffix, (k, existing) -> {
            if (existing == null || existing.windowEnd().isBefore(now)) {
                return new LocalWindowBucket(now.plus(properties.manualRefreshWindow()), new AtomicInteger(1));
            }
            existing.count().incrementAndGet();
            return existing;
        });

        if (bucket.count().get() > properties.manualRefreshMaxRequests()) {
            throw new RateLimitExceededException(
                    retryAfterSec,
                    "Live spend refresh rate limit exceeded. Please wait before requesting another recalculation."
            );
        }
    }

    private record LocalWindowBucket(Instant windowEnd, AtomicInteger count) {
    }
}
