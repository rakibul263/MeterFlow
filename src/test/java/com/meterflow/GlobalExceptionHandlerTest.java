package com.meterflow;

import com.meterflow.shared.config.MeterFlowObservabilityProperties;
import com.meterflow.shared.config.MeterFlowSecurityProperties;
import com.meterflow.shared.exception.GlobalExceptionHandler;
import com.meterflow.shared.exception.InfrastructureErrorCode;
import com.meterflow.shared.exception.MeterFlowException;
import com.meterflow.shared.exception.ProblemDetailFactory;
import com.meterflow.shared.logging.CorrelationIdFilter;
import com.meterflow.shared.security.JwtAuthenticationFilter;
import com.meterflow.shared.security.RestAccessDeniedHandler;
import com.meterflow.shared.security.RestAuthenticationEntryPoint;
import com.meterflow.shared.security.SecurityConfig;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies RFC 9457 Problem Details error handling, validation formatting, security 401 behavior,
 * and correlation ID propagation without polluting main source with dummy controllers.
 */
@WebMvcTest(controllers = GlobalExceptionHandlerTest.TestProbeController.class)
@ActiveProfiles("test")
@Import({
        GlobalExceptionHandlerTest.TestProbeController.class,
        GlobalExceptionHandler.class,
        ProblemDetailFactory.class,
        CorrelationIdFilter.class,
        JwtAuthenticationFilter.class,
        SecurityConfig.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class
})
@EnableConfigurationProperties({
        MeterFlowObservabilityProperties.class,
        MeterFlowSecurityProperties.class
})
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void unauthenticatedRequestReturnsRfc9457UnauthorizedWithCorrelationId() throws Exception {
        mockMvc.perform(get("/api/v1/test-probes/domain-error")
                        .header("X-Correlation-Id", "corr-sec-401"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Correlation-Id", "corr-sec-401"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"))
                .andExpect(jsonPath("$.correlationId").value("corr-sec-401"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @WithMockUser
    void validationFailuresReturnFieldErrorsInProblemDetail() throws Exception {
        mockMvc.perform(post("/api/v1/test-probes/validate")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"count\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors", hasSize(2)));
    }

    @Test
    @WithMockUser
    void domainExceptionsPreserveConfiguredStatusAndErrorCode() throws Exception {
        mockMvc.perform(get("/api/v1/test-probes/domain-error"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.detail").value("Sample entity missing"));
    }

    @Test
    @WithMockUser
    void unexpectedExceptionsDoNotLeakInternalDetailsOrStackTraces() throws Exception {
        mockMvc.perform(get("/api/v1/test-probes/unexpected-error"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INTERNAL_SERVER_ERROR"))
                .andExpect(jsonPath("$.detail").value("An unexpected internal error occurred."))
                .andExpect(content().string(not(containsString("secret-db-password"))));
    }

    @RestController
    @RequestMapping("/api/v1/test-probes")
    static class TestProbeController {

        @PostMapping("/validate")
        String validate(@Valid @RequestBody ProbeRequest request) {
            return request.name();
        }

        @GetMapping("/domain-error")
        String domainError() {
            throw new ProbeNotFoundException("Sample entity missing");
        }

        @GetMapping("/unexpected-error")
        String unexpectedError() {
            throw new IllegalStateException("Internal JDBC leak secret-db-password");
        }
    }

    record ProbeRequest(@NotBlank String name, @Positive int count) {
    }

    static class ProbeNotFoundException extends MeterFlowException {
        ProbeNotFoundException(String message) {
            super(InfrastructureErrorCode.RESOURCE_NOT_FOUND, message);
        }
    }
}
