package com.meterflow;

import com.meterflow.metering.api.AggregationRunResponse;
import com.meterflow.metering.api.AggregationRunStatus;
import com.meterflow.metering.api.AggregationRunType;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.UsageAggregationController;
import com.meterflow.metering.api.UsageAggregationResponse;
import com.meterflow.metering.api.UsageAggregationTraceResponse;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.metering.application.AggregationQueryAndRecomputationService;
import com.meterflow.metering.domain.MeteringErrorCode;
import com.meterflow.metering.domain.MeteringException;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.config.MeterFlowObservabilityProperties;
import com.meterflow.shared.config.MeterFlowSecurityProperties;
import com.meterflow.shared.exception.GlobalExceptionHandler;
import com.meterflow.shared.exception.ProblemDetailFactory;
import com.meterflow.shared.logging.CorrelationIdFilter;
import com.meterflow.shared.security.AccessTokenAuthenticator;
import com.meterflow.shared.security.JwtAuthenticationFilter;
import com.meterflow.shared.security.RestAccessDeniedHandler;
import com.meterflow.shared.security.RestAuthenticationEntryPoint;
import com.meterflow.shared.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WebMvc slice tests verifying Phase 4 traceability endpoints, auth gates, pagination bounds,
 * and RFC 9457 error formatting.
 */
@WebMvcTest(controllers = UsageAggregationController.class)
@ActiveProfiles("test")
@Import({
        GlobalExceptionHandler.class,
        ProblemDetailFactory.class,
        CorrelationIdFilter.class,
        JwtAuthenticationFilter.class,
        SecurityConfig.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        CurrentActorAccessor.class
})
@EnableConfigurationProperties({
        MeterFlowObservabilityProperties.class,
        MeterFlowSecurityProperties.class
})
class AggregationTraceabilitySliceTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AggregationQueryAndRecomputationService aggregationService;

    @MockitoBean
    private AccessTokenAuthenticator tokenAuthenticator;

    @Test
    void rejectsUnauthenticatedCallsToAggregationEndpoints() throws Exception {
        mockMvc.perform(get("/api/v1/usage/aggregations"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(post("/api/v1/usage/aggregations/recompute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));
    }

    @Test
    void exposesTraceabilityEndpointsAndRejectsInvalidPaginationOrWindow() throws Exception {
        when(tokenAuthenticator.authenticateBearerToken("owner-token"))
                .thenReturn(Optional.of(new AuthenticatedActor(UUID.randomUUID(), "owner@acme.io", PlatformRole.USER)));

        UUID aggId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        Instant start = Instant.parse("2026-12-08T00:00:00Z");
        Instant end = Instant.parse("2026-12-09T00:00:00Z");

        var summary = new UsageAggregationResponse(
                aggId, orgId, custId, metricId, "AI_TOKENS", AggregationType.SUM,
                WindowGranularity.DAILY, start, end, new BigDecimal("45"), null, null,
                3L, 2L, 0L, start.plusSeconds(10), start.plusSeconds(30), null, null, end);

        when(aggregationService.getAggregation(isNull(), eq(aggId))).thenReturn(summary);
        when(aggregationService.getAggregationTrace(isNull(), eq(aggId), eq(0), eq(20)))
                .thenReturn(new UsageAggregationTraceResponse(
                        aggId, orgId, custId, metricId, "AI_TOKENS", "AI Tokens", "tokens",
                        AggregationType.SUM, null, WindowGranularity.DAILY, start, end,
                        List.of(), new BigDecimal("45"), null, null, 3L, 2L, 0L, end,
                        List.of(), new PagedResponse<>(List.of(), new PagedResponse.PageMetadata(0, 20, 0, 0, false, false))));
        when(aggregationService.triggerRecompute(isNull(), any()))
                .thenReturn(new AggregationRunResponse(
                        runId, orgId, AggregationRunType.RECOMPUTATION, AggregationRunStatus.COMPLETED,
                        custId, metricId, WindowGranularity.DAILY, start, end,
                        3L, 0L, 3L, 0L, List.of(), null, start, end, summary))
                .thenThrow(new MeteringException(
                        MeteringErrorCode.INVALID_AGGREGATION_WINDOW, "windowEnd must be strictly after windowStart"));

        mockMvc.perform(get("/api/v1/usage/aggregations/" + aggId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aggregatedValue").value(45))
                .andExpect(jsonPath("$.resultRevision").value(2));

        mockMvc.perform(get("/api/v1/usage/aggregations/" + aggId + "/trace")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metricCode").value("AI_TOKENS"))
                .andExpect(jsonPath("$.eventCount").value(3));

        mockMvc.perform(post("/api/v1/usage/aggregations/recompute")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "metricId": "%s",
                                  "granularity": "DAILY",
                                  "windowStart": "2026-12-08T00:00:00Z",
                                  "windowEnd": "2026-12-09T00:00:00Z",
                                  "reconcileOnly": false,
                                  "applyCorrectionsOnMismatch": false
                                }
                                """.formatted(custId, metricId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // Invalid window fails with 422
        mockMvc.perform(post("/api/v1/usage/aggregations/recompute")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "metricId": "%s",
                                  "granularity": "DAILY",
                                  "windowStart": "2026-12-09T00:00:00Z",
                                  "windowEnd": "2026-12-08T00:00:00Z"
                                }
                                """.formatted(custId, metricId)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("INVALID_AGGREGATION_WINDOW"));

        // Page size > 100 rejected
        mockMvc.perform(get("/api/v1/usage/aggregations?size=101")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }
}
