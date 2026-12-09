package com.meterflow.reporting.api;

import com.meterflow.shared.exception.InfrastructureErrorCode;
import com.meterflow.shared.exception.MeterFlowException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Ensures MVC Thymeleaf portal controllers render HTML error redirects/views instead of
 * falling through to the JSON REST ProblemDetails handler.
 */
@ControllerAdvice(assignableTypes = {
        UiAuthController.class,
        AdminPortalController.class,
        CustomerPortalController.class
})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class UiMvcExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(UiMvcExceptionHandler.class);

    @ExceptionHandler(AccessDeniedException.class)
    public String handleAccessDenied() {
        return "redirect:/forbidden";
    }

    @ExceptionHandler(AuthenticationException.class)
    public String handleAuthenticationRequired() {
        return "redirect:/login";
    }

    @ExceptionHandler(MeterFlowException.class)
    public String handleMeterFlowException(MeterFlowException ex, Model model) {
        if (ex.getErrorCode() == InfrastructureErrorCode.AUTHENTICATION_REQUIRED) {
            return "redirect:/login";
        }
        if (ex.getErrorCode() == InfrastructureErrorCode.ACCESS_DENIED) {
            return "redirect:/forbidden";
        }
        model.addAttribute("statusCode", ex.getErrorCode().status().value());
        model.addAttribute("errorTitle", ex.getErrorCode().title());
        model.addAttribute("errorMessage", ex.getMessage());
        return "error/error";
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public String handleUnexpected(Exception ex, Model model) {
        log.error("Unhandled MVC UI rendering error", ex);
        model.addAttribute("statusCode", 500);
        model.addAttribute("errorTitle", "Unable to render view");
        model.addAttribute("errorMessage", "An unexpected error occurred while rendering this page. Please try again.");
        return "error/error";
    }
}
