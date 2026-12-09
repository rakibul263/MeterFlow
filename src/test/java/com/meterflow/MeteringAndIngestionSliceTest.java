package com.meterflow;

import com.meterflow.metering.api.BatchIngestionResponse;
import com.meterflow.metering.api.BatchIngestionResultItem;
import com.meterflow.metering.api.BatchIngestionStatus;
import com.meterflow.metering.api.EventIngestionStatus;
import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.MetricCatalogueController;
import com.meterflow.metering.api.ProcessingStatus;
import com.meterflow.metering.api.UsageIngestionController;
import com.meterflow.metering.application.BatchIngestionService;
import com.meterflow.metering.application.MeterFlowIngestionProperties;
import com.meterflow.metering.application.MetricCatalogueService;
import com.meterflow.metering.application.UsageQueryService;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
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

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WebMvc slice tests validating Phase 3 endpoint authentication, batch boundary validation (0, 1000, 1001),
 * malformed JSON, unsupported media type, and 202 vs 207 status mapping.
 */
@WebMvcTest(controllers = {MetricCatalogueController.class, UsageIngestionController.class})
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
        MeterFlowSecurityProperties.class,
        MeterFlowIngestionProperties.class
})
class MeteringAndIngestionSliceTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MetricCatalogueService metricCatalogueService;

    @MockitoBean
    private BatchIngestionService batchIngestionService;

    @MockitoBean
    private UsageQueryService usageQueryService;

    @MockitoBean
    private AccessTokenAuthenticator tokenAuthenticator;

    @Test
    void rejectsUnauthenticatedCallsToMetricsAndIngestion() throws Exception {
        mockMvc.perform(get("/api/v1/metrics"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"events\":[]}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));
    }

    @Test
    void validatesBatchEnvelopeBoundsContentTypeAndMalformedJson() throws Exception {
        stubAuthenticatedActor("dev-token");

        // Empty batch rejected with 400
        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"events\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // 1,001 events rejected with 400
        String tooManyJson = buildBatchPayload(1001);
        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tooManyJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // Malformed JSON rejected with 400
        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MALFORMED_REQUEST_BODY"));

        // Wrong content type rejected with 415
        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.errorCode").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void returns202ForAcceptedBatchOf1000And207ForPartialAcceptance() throws Exception {
        stubAuthenticatedActor("owner-token");

        when(batchIngestionService.ingestBatch(isNull(), any()))
                .thenReturn(new BatchIngestionResponse(
                        UUID.randomUUID(), 1000, 1000, 0, 0, 0, BatchIngestionStatus.ACCEPTED, List.of()))
                .thenReturn(new BatchIngestionResponse(
                        UUID.randomUUID(),
                        2,
                        1,
                        0,
                        0,
                        1,
                        BatchIngestionStatus.PARTIALLY_ACCEPTED,
                        List.of(
                                new BatchIngestionResultItem(0, "k1", EventIngestionStatus.ACCEPTED, UUID.randomUUID(),
                                        LateArrivalStatus.PENDING_PERIOD_RESOLUTION, ProcessingStatus.PENDING, null, null),
                                new BatchIngestionResultItem(1, "k2", EventIngestionStatus.REJECTED, null,
                                        null, null, "QUANTITY_INVALID", "Quantity must be >= 0.")
                        )));

        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(buildBatchPayload(1000)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.accepted").value(1000));

        mockMvc.perform(post("/api/v1/usage-events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(buildBatchPayload(2)))
                .andExpect(status().is(207))
                .andExpect(jsonPath("$.status").value("PARTIALLY_ACCEPTED"))
                .andExpect(jsonPath("$.rejected").value(1));
    }

    @Test
    void rejectsOversizedIngestionPayloadOver2MiB() throws Exception {
        stubAuthenticatedActor("owner-token");
        String pad = "x".repeat(450);
        StringBuilder oversized = new StringBuilder(2_300_000);
        oversized.append("{\"events\":[");
        UUID custId = UUID.fromString("019446a0-1000-7000-8000-000000000001");
        for (int i = 0; i < 450; i++) {
            if (i > 0) oversized.append(',');
            oversized.append("{\"customerId\":\"").append(custId)
                    .append("\",\"metricCode\":\"API_REQUESTS\",\"quantity\":1,\"timestamp\":\"2026-12-08T10:30:00Z\",\"idempotencyKey\":\"big-")
                    .append(i).append("\",\"properties\":{\"p1\":\"").append(pad)
                    .append("\",\"p2\":\"").append(pad).append("\",\"p3\":\"").append(pad)
                    .append("\",\"p4\":\"").append(pad).append("\",\"p5\":\"").append(pad)
                    .append("\",\"p6\":\"").append(pad).append("\",\"p7\":\"").append(pad)
                    .append("\",\"p8\":\"").append(pad).append("\",\"p9\":\"").append(pad)
                    .append("\",\"p10\":\"").append(pad).append("\"}}");
        }
        oversized.append("]}");

        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oversized.toString()))
                .andExpect(status().is(413))
                .andExpect(jsonPath("$.errorCode").value("PAYLOAD_TOO_LARGE"));
    }

    private void stubAuthenticatedActor(String token) {
        when(tokenAuthenticator.authenticateBearerToken(token))
                .thenReturn(Optional.of(new AuthenticatedActor(UUID.randomUUID(), "dev@acme.io", PlatformRole.USER)));
    }

    private String buildBatchPayload(int count) {
        StringBuilder sb = new StringBuilder(count * 120);
        sb.append("{\"events\":[");
        UUID custId = UUID.fromString("019446a0-1000-7000-8000-000000000001");
        for (int i = 0; i < count; i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"customerId\":\"").append(custId)
                    .append("\",\"metricCode\":\"API_REQUESTS\",\"quantity\":1,\"timestamp\":\"2026-12-08T10:30:00Z\",\"idempotencyKey\":\"k-")
                    .append(i).append("\"}");
        }
        sb.append("]}");
        return sb.toString();
    }
}
