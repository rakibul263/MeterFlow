package com.meterflow.shared.exception;

import com.meterflow.shared.logging.CorrelationIdContext;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Instant;
import java.util.List;

/**
 * Constructs uniform RFC 9457 Problem Details payloads enriched with MeterFlow error codes and correlation IDs.
 */
@Component
public class ProblemDetailFactory {

    private static final String ERROR_TYPE_BASE = "https://meterflow.dev/errors/";

    public ProblemDetail create(ErrorCode errorCode, String detail, HttpServletRequest request) {
        return create(errorCode, detail, request, List.of());
    }

    public ProblemDetail create(
            ErrorCode errorCode,
            String detail,
            HttpServletRequest request,
            List<FieldViolation> violations
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(errorCode.status(), detail);
        problem.setType(URI.create(ERROR_TYPE_BASE + errorCode.typeSlug()));
        problem.setTitle(errorCode.title());
        if (request != null) {
            problem.setInstance(URI.create(request.getRequestURI()));
        }
        problem.setProperty("errorCode", errorCode.code());
        problem.setProperty("timestamp", Instant.now().toString());
        String correlationId = MDC.get(CorrelationIdContext.CORRELATION_ID_MDC_KEY);
        if (correlationId != null) {
            problem.setProperty("correlationId", correlationId);
        }
        String traceId = MDC.get(CorrelationIdContext.TRACE_ID_MDC_KEY);
        if (traceId != null) {
            problem.setProperty("traceId", traceId);
        }
        if (violations != null && !violations.isEmpty()) {
            problem.setProperty("errors", violations);
        }
        return problem;
    }

    public record FieldViolation(String field, String code, String message) {
    }
}
