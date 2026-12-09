package com.meterflow.shared.exception;

/**
 * Thrown when an authentication endpoint exceeds configured request rate limits.
 */
public class RateLimitExceededException extends MeterFlowException {

    private final long retryAfterSeconds;

    public RateLimitExceededException(long retryAfterSeconds, String message) {
        super(InfrastructureErrorCode.RATE_LIMIT_EXCEEDED, message);
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
