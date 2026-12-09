package com.meterflow.shared.logging;

/**
 * Shared MDC keys and diagnostic header constants.
 */
public final class CorrelationIdContext {

    public static final String CORRELATION_ID_MDC_KEY = "correlationId";
    public static final String TRACE_ID_MDC_KEY = "traceId";

    private CorrelationIdContext() {
    }
}
