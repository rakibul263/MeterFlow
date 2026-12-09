package com.meterflow.livespend.domain;

import com.meterflow.livespend.api.EstimateFreshnessStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Evaluates live-spend snapshot and cache freshness against configured staleness windows.
 */
@Component
public class SpendFreshnessEvaluator {

    public boolean isFresh(boolean needsRefresh, Instant lastCalculatedAt, Instant now, Duration maxStaleAge) {
        return status(needsRefresh, lastCalculatedAt, now, maxStaleAge) == EstimateFreshnessStatus.FRESH;
    }

    public EstimateFreshnessStatus status(
            boolean needsRefresh,
            Instant lastCalculatedAt,
            Instant now,
            Duration maxStaleAge
    ) {
        if (needsRefresh) {
            return EstimateFreshnessStatus.REFRESH_REQUIRED;
        }
        if (lastCalculatedAt == null || maxStaleAge == null || now == null) {
            return EstimateFreshnessStatus.STALE;
        }
        if (lastCalculatedAt.plus(maxStaleAge).isBefore(now)) {
            return EstimateFreshnessStatus.STALE;
        }
        return EstimateFreshnessStatus.FRESH;
    }
}
