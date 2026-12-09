package com.meterflow.shared.exception;

import com.meterflow.shared.config.MeterFlowObservabilityProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

/**
 * Global exception translator producing RFC 9457 Problem Details without leaking stack traces or internals.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final ProblemDetailFactory problemDetailFactory;
    private final MeterFlowObservabilityProperties observabilityProperties;

    public GlobalExceptionHandler(
            ProblemDetailFactory problemDetailFactory,
            MeterFlowObservabilityProperties observabilityProperties
    ) {
        this.problemDetailFactory = problemDetailFactory;
        this.observabilityProperties = observabilityProperties;
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ProblemDetail> handleRateLimit(
            RateLimitExceededException ex,
            HttpServletRequest request
    ) {
        ProblemDetail problem = problemDetailFactory.create(ex.getErrorCode(), ex.getMessage(), request);
        return ResponseEntity.status(problem.getStatus())
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> handleOptimisticLock(
            ObjectOptimisticLockingFailureException ex,
            HttpServletRequest request
    ) {
        ProblemDetail problem = problemDetailFactory.create(
                InfrastructureErrorCode.CONFLICT,
                "The resource was concurrently modified. Please retry your request.",
                request
        );
        return respond(problem);
    }

    @ExceptionHandler(MeterFlowException.class)
    public ResponseEntity<ProblemDetail> handleMeterFlowException(
            MeterFlowException ex,
            HttpServletRequest request
    ) {
        ProblemDetail problem = problemDetailFactory.create(ex.getErrorCode(), ex.getMessage(), request);
        return respond(problem);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(
            MethodArgumentNotValidException ex,
            HttpServletRequest request
    ) {
        List<ProblemDetailFactory.FieldViolation> violations = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(this::toViolation)
                .toList();
        ProblemDetail problem = problemDetailFactory.create(
                InfrastructureErrorCode.VALIDATION_FAILED,
                "One or more request fields failed validation constraints.",
                request,
                violations
        );
        return respond(problem);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ProblemDetail> handleMethodValidation(
            HandlerMethodValidationException ex,
            HttpServletRequest request
    ) {
        ProblemDetail problem = problemDetailFactory.create(
                InfrastructureErrorCode.VALIDATION_FAILED,
                "Request parameter validation failed.",
                request
        );
        return respond(problem);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(
            ConstraintViolationException ex,
            HttpServletRequest request
    ) {
        List<ProblemDetailFactory.FieldViolation> violations = ex.getConstraintViolations()
                .stream()
                .map(cv -> new ProblemDetailFactory.FieldViolation(
                        cv.getPropertyPath().toString(),
                        "ConstraintViolation",
                        cv.getMessage() != null ? cv.getMessage() : "Invalid value"
                ))
                .toList();
        ProblemDetail problem = problemDetailFactory.create(
                InfrastructureErrorCode.VALIDATION_FAILED,
                "One or more request parameters failed validation constraints.",
                request,
                violations
        );
        return respond(problem);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleMalformedJson(
            HttpMessageNotReadableException ex,
            HttpServletRequest request
    ) {
        String detail = observabilityProperties.includeErrorDetails()
                ? "Malformed JSON request payload."
                : "Request body could not be parsed.";
        ProblemDetail problem = problemDetailFactory.create(
                InfrastructureErrorCode.MALFORMED_REQUEST_BODY,
                detail,
                request
        );
        return respond(problem);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ProblemDetail> handleAuthentication(
            AuthenticationException ex,
            HttpServletRequest request
    ) {
        ProblemDetail problem = problemDetailFactory.create(
                InfrastructureErrorCode.AUTHENTICATION_REQUIRED,
                "Authentication is required to access this resource.",
                request
        );
        return respond(problem);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDenied(
            AccessDeniedException ex,
            HttpServletRequest request
    ) {
        ProblemDetail problem = problemDetailFactory.create(
                InfrastructureErrorCode.ACCESS_DENIED,
                "You do not have permission to access this resource.",
                request
        );
        return respond(problem);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ProblemDetail> handleNotFound(
            NoResourceFoundException ex,
            HttpServletRequest request
    ) {
        ProblemDetail problem = problemDetailFactory.create(
                InfrastructureErrorCode.RESOURCE_NOT_FOUND,
                "The requested resource was not found.",
                request
        );
        return respond(problem);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMethodNotAllowed(
            HttpRequestMethodNotSupportedException ex,
            HttpServletRequest request
    ) {
        ProblemDetail problem = problemDetailFactory.create(
                InfrastructureErrorCode.METHOD_NOT_ALLOWED,
                "HTTP method is not supported for this endpoint.",
                request
        );
        return respond(problem);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleUnsupportedMediaType(
            HttpMediaTypeNotSupportedException ex,
            HttpServletRequest request
    ) {
        ProblemDetail problem = problemDetailFactory.create(
                InfrastructureErrorCode.UNSUPPORTED_MEDIA_TYPE,
                "Content-Type must be application/json.",
                request
        );
        return respond(problem);
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingRequestHeaderException.class})
    public ResponseEntity<ProblemDetail> handleRequestBindingErrors(
            Exception ex,
            HttpServletRequest request
    ) {
        String message = ex instanceof MethodArgumentTypeMismatchException mismatch
                ? "Invalid parameter value for '" + mismatch.getName() + "'."
                : "Required request header is missing or invalid.";
        ProblemDetail problem = problemDetailFactory.create(
                InfrastructureErrorCode.VALIDATION_FAILED,
                message,
                request
        );
        return respond(problem);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(
            Exception ex,
            HttpServletRequest request
    ) {
        log.error("Unhandled server exception on path={}", request.getRequestURI(), ex);
        ProblemDetail problem = problemDetailFactory.create(
                InfrastructureErrorCode.INTERNAL_SERVER_ERROR,
                "An unexpected internal error occurred.",
                request
        );
        return respond(problem);
    }

    private ProblemDetailFactory.FieldViolation toViolation(FieldError error) {
        String code = error.getCode() != null ? error.getCode() : "Invalid";
        String message = error.getDefaultMessage() != null ? error.getDefaultMessage() : "Invalid value";
        return new ProblemDetailFactory.FieldViolation(error.getField(), code, message);
    }

    private ResponseEntity<ProblemDetail> respond(ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
