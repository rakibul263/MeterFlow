package com.meterflow.shared.api;

import org.slf4j.MDC;

/**
 * Exposes the active request correlation identifier from MDC across module boundaries.
 */
public final class CorrelationContext {

    public static final String MDC_KEY = "correlationId";

    private CorrelationContext() {
    }

    public static String currentCorrelationId() {
        return MDC.get(MDC_KEY);
    }
}

