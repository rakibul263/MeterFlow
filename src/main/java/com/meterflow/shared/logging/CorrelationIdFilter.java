package com.meterflow.shared.logging;

import com.meterflow.shared.config.MeterFlowObservabilityProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Propagates or assigns a sanitized correlation ID per HTTP request into SLF4J MDC and response headers.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class CorrelationIdFilter extends OncePerRequestFilter {

    private static final Pattern SAFE_CORRELATION_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    private final MeterFlowObservabilityProperties observabilityProperties;

    public CorrelationIdFilter(MeterFlowObservabilityProperties observabilityProperties) {
        this.observabilityProperties = observabilityProperties;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String headerName = observabilityProperties.correlationHeader();
        String incoming = request.getHeader(headerName);
        String correlationId = isValidCorrelationId(incoming) ? incoming : UUID.randomUUID().toString();

        MDC.put(CorrelationIdContext.CORRELATION_ID_MDC_KEY, correlationId);
        response.setHeader(headerName, correlationId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(CorrelationIdContext.CORRELATION_ID_MDC_KEY);
        }
    }

    private boolean isValidCorrelationId(String candidate) {
        return candidate != null && SAFE_CORRELATION_PATTERN.matcher(candidate).matches();
    }
}
