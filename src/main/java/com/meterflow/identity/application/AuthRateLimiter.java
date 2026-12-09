package com.meterflow.identity.application;

import com.meterflow.shared.exception.RateLimitExceededException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Atomic Redis-backed fixed-window rate limiter protecting public authentication endpoints.
 */
@Service
public class AuthRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(AuthRateLimiter.class);

    private static final DefaultRedisScript<Long> INCREMENT_SCRIPT = new DefaultRedisScript<>(
            "local count = redis.call('INCR', KEYS[1]) " +
            "if count == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end " +
            "return count",
            Long.class
    );

    private final MeterFlowAuthProperties authProperties;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;

    public AuthRateLimiter(
            MeterFlowAuthProperties authProperties,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider
    ) {
        this.authProperties = authProperties;
        this.redisTemplateProvider = redisTemplateProvider;
    }

    public void checkAllowed(String endpointKey, String clientKey) {
        if (!authProperties.rateLimitEnabled()) {
            return;
        }
        StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate == null) {
            return;
        }
        String normalizedClient = (clientKey == null || clientKey.isBlank()) ? "unknown" : clientKey;
        String key = "meterflow:ratelimit:auth:" + endpointKey + ":" + normalizedClient;
        long windowMillis = authProperties.rateLimitWindow().toMillis();

        Long attempts;
        try {
            attempts = redisTemplate.execute(
                    INCREMENT_SCRIPT,
                    List.of(key),
                    String.valueOf(windowMillis)
            );
        } catch (Exception ex) {
            // Do not blackhole auth traffic if optional cache node hiccups
            log.warn("Auth rate limiter skipped due to Redis unavailability on endpoint={}", endpointKey);
            return;
        }

        if (attempts != null && attempts > authProperties.rateLimitMaxAttempts()) {
            long retryAfterSec = Math.max(1L, authProperties.rateLimitWindow().toSeconds());
            throw new RateLimitExceededException(
                    retryAfterSec,
                    "Too many authentication requests. Please retry later."
            );
        }
    }
}
