package com.meterflow;

import com.meterflow.identity.application.AuthRateLimiter;
import com.meterflow.identity.application.MeterFlowAuthProperties;
import com.meterflow.shared.exception.RateLimitExceededException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit test verifying atomic Redis rate-limiter enforcement and 429 retry-after calculation.
 */
class RateLimiterTest {

    @Test
    @SuppressWarnings("unchecked")
    void throwsRateLimitExceededWhenAttemptCountCrossesThreshold() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(redisTemplate);

        MeterFlowAuthProperties props = new MeterFlowAuthProperties(10, true, 3, Duration.ofSeconds(60));
        AuthRateLimiter limiter = new AuthRateLimiter(props, provider);

        when(redisTemplate.execute(any(RedisScript.class), eq(List.of("meterflow:ratelimit:auth:login:10.0.0.1")), eq("60000")))
                .thenReturn(1L, 2L, 3L, 4L);

        limiter.checkAllowed("login", "10.0.0.1");
        limiter.checkAllowed("login", "10.0.0.1");
        limiter.checkAllowed("login", "10.0.0.1");

        assertThatThrownBy(() -> limiter.checkAllowed("login", "10.0.0.1"))
                .isInstanceOf(RateLimitExceededException.class)
                .satisfies(ex -> assertThat(((RateLimitExceededException) ex).getRetryAfterSeconds()).isEqualTo(60L));
    }
}
