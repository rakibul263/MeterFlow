package com.meterflow.webhook.domain;

import com.meterflow.webhook.api.WebhookFailureCategory;
import com.meterflow.webhook.api.WebhookRetryDecision;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Classifies HTTP/network/SSRF delivery outcomes and calculates exponential backoff retry instants,
 * honoring bounded integer {@code Retry-After} headers on HTTP 429 responses.
 */
@Component
public class WebhookRetryPolicy {

    public static final List<Long> DEFAULT_BACKOFF_SECONDS = List.of(
            60L,    // 1 minute (Attempt 2)
            300L,   // 5 minutes (Attempt 3)
            900L,   // 15 minutes (Attempt 4)
            3600L,  // 1 hour (Attempt 5)
            21600L, // 6 hours (Attempt 6)
            86400L  // 24 hours (Attempt 7)
    );

    public RetryClassification evaluateOutcome(
            int attemptNumber,
            int maxAttempts,
            Integer httpStatus,
            WebhookFailureCategory networkOrSecurityFailure,
            Long retryAfterHeaderSeconds,
            List<Long> configuredBackoffSeconds,
            long minRetryAfterSeconds,
            long maxRetryAfterSeconds,
            Instant now
    ) {
        Objects.requireNonNull(now, "now must not be null");

        if (networkOrSecurityFailure != null && networkOrSecurityFailure != WebhookFailureCategory.NONE) {
            if (networkOrSecurityFailure == WebhookFailureCategory.SSRF_BLOCKED
                    || networkOrSecurityFailure == WebhookFailureCategory.REDIRECT_BLOCKED) {
                return new RetryClassification(
                        networkOrSecurityFailure,
                        WebhookRetryDecision.FAILED_PERMANENTLY,
                        null
                );
            }
            return retryOrFailPermanently(
                    networkOrSecurityFailure, attemptNumber, maxAttempts,
                    null, configuredBackoffSeconds, minRetryAfterSeconds, maxRetryAfterSeconds, now);
        }

        if (httpStatus != null && httpStatus >= 200 && httpStatus <= 299) {
            return new RetryClassification(WebhookFailureCategory.NONE, WebhookRetryDecision.SUCCEEDED, null);
        }

        if (httpStatus != null && httpStatus >= 300 && httpStatus <= 399) {
            return new RetryClassification(
                    WebhookFailureCategory.REDIRECT_BLOCKED,
                    WebhookRetryDecision.FAILED_PERMANENTLY,
                    null
            );
        }

        if (httpStatus != null && httpStatus == 429) {
            return retryOrFailPermanently(
                    WebhookFailureCategory.HTTP_429, attemptNumber, maxAttempts,
                    retryAfterHeaderSeconds, configuredBackoffSeconds, minRetryAfterSeconds, maxRetryAfterSeconds, now);
        }

        if (httpStatus != null && httpStatus >= 400 && httpStatus <= 499) {
            return new RetryClassification(
                    WebhookFailureCategory.HTTP_4XX,
                    WebhookRetryDecision.FAILED_PERMANENTLY,
                    null
            );
        }

        return retryOrFailPermanently(
                WebhookFailureCategory.HTTP_5XX, attemptNumber, maxAttempts,
                null, configuredBackoffSeconds, minRetryAfterSeconds, maxRetryAfterSeconds, now);
    }

    public Duration computeBackoffDuration(
            int failedAttemptNumber,
            List<Long> configuredBackoffSeconds,
            Long retryAfterHeaderSeconds,
            long minRetryAfterSeconds,
            long maxRetryAfterSeconds
    ) {
        long clampedMin = Math.max(1L, minRetryAfterSeconds);
        long clampedMax = Math.max(clampedMin, maxRetryAfterSeconds);
        if (retryAfterHeaderSeconds != null && retryAfterHeaderSeconds > 0) {
            long bounded = Math.min(clampedMax, Math.max(clampedMin, retryAfterHeaderSeconds));
            return Duration.ofSeconds(bounded);
        }
        List<Long> schedule = (configuredBackoffSeconds == null || configuredBackoffSeconds.isEmpty())
                ? DEFAULT_BACKOFF_SECONDS
                : configuredBackoffSeconds;
        int idx = Math.min(Math.max(0, failedAttemptNumber - 1), schedule.size() - 1);
        long seconds = Math.max(1L, schedule.get(idx));
        return Duration.ofSeconds(seconds);
    }

    private RetryClassification retryOrFailPermanently(
            WebhookFailureCategory category,
            int attemptNumber,
            int maxAttempts,
            Long retryAfterSeconds,
            List<Long> configuredBackoffSeconds,
            long minRetryAfterSeconds,
            long maxRetryAfterSeconds,
            Instant now
    ) {
        if (attemptNumber >= maxAttempts) {
            return new RetryClassification(category, WebhookRetryDecision.FAILED_PERMANENTLY, null);
        }
        Duration delay = computeBackoffDuration(
                attemptNumber, configuredBackoffSeconds, retryAfterSeconds, minRetryAfterSeconds, maxRetryAfterSeconds);
        return new RetryClassification(
                category, WebhookRetryDecision.RETRY_SCHEDULED, now.plus(delay));
    }

    public record RetryClassification(
            WebhookFailureCategory category,
            WebhookRetryDecision decision,
            Instant nextRetryAt
    ) {
    }
}
