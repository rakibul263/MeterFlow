package com.meterflow.webhook;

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
import com.meterflow.webhook.api.WebhookDeliveryController;
import com.meterflow.webhook.api.WebhookDeliveryDetailResponse;
import com.meterflow.webhook.api.WebhookDeliveryResponse;
import com.meterflow.webhook.api.WebhookDeliveryStatus;
import com.meterflow.webhook.api.WebhookEndpointController;
import com.meterflow.webhook.api.WebhookEndpointCreatedResponse;
import com.meterflow.webhook.api.WebhookEndpointResponse;
import com.meterflow.webhook.api.WebhookEventType;
import com.meterflow.webhook.api.WebhookFailureCategory;
import com.meterflow.webhook.application.WebhookDeliveryService;
import com.meterflow.webhook.application.WebhookEndpointService;
import com.meterflow.webhook.domain.WebhookErrorCode;
import com.meterflow.webhook.domain.WebhookException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {WebhookEndpointController.class, WebhookDeliveryController.class})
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
class WebhookControllerSliceTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private WebhookEndpointService endpointService;
    @MockitoBean private WebhookDeliveryService deliveryService;
    @MockitoBean private AccessTokenAuthenticator tokenAuthenticator;

    @Test
    void rejectsUnauthenticatedRequestsAndEnforcesValidationSecretRedactionRbacAndProblemDetails() throws Exception {
        mockMvc.perform(get("/api/v1/customer/webhook-endpoints"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));

        UUID userId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        UUID deliveryId = UUID.randomUUID();
        Instant now = Instant.parse("2026-10-05T10:00:00Z");

        when(tokenAuthenticator.authenticateBearerToken("dev-token"))
                .thenReturn(Optional.of(new AuthenticatedActor(userId, "dev@acme.io", PlatformRole.USER)));

        // Validation failure: empty subscribedEvents and blank URL
        mockMvc.perform(post("/api/v1/customer/webhook-endpoints")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"\",\"subscribedEvents\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // SSRF 422 Problem Details mapped cleanly
        doThrow(new WebhookException(WebhookErrorCode.SSRF_TARGET_REJECTED, "Loopback destination rejected"))
                .when(endpointService).createEndpoint(any(), any(), any());
        mockMvc.perform(post("/api/v1/customer/webhook-endpoints")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "url": "https://127.0.0.1/hook",
                                  "subscribedEvents": ["invoice.finalised"]
                                }
                                """))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("SSRF_TARGET_REJECTED"));

        // Create endpoint returns 201 with one-time signingSecret
        WebhookEndpointResponse summary = new WebhookEndpointResponse(
                endpointId, orgId, null, "https://hooks.acme.example/v1", "Billing Hook",
                true, Set.of(WebhookEventType.INVOICE_FINALISED, WebhookEventType.PAYMENT_FAILED),
                "whsec_112233", 1, null, null, null, 0L, now, now
        );
        doReturn(new WebhookEndpointCreatedResponse(
                summary, "whsec_11223344556677889900aabbccddeeff", 1, "Store securely; not shown again."
        )).when(endpointService).createEndpoint(any(), any(), any());
        mockMvc.perform(post("/api/v1/customer/webhook-endpoints")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "url": "https://hooks.acme.example/v1",
                                  "description": "Billing Hook",
                                  "subscribedEvents": ["invoice.finalised", "payment.failed"]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.signingSecret").value("whsec_11223344556677889900aabbccddeeff"))
                .andExpect(jsonPath("$.endpoint.subscribedEvents").isArray());

        // GET endpoint never exposes plaintext signingSecret
        when(endpointService.getEndpoint(any(), any())).thenReturn(summary);
        mockMvc.perform(get("/api/v1/customer/webhook-endpoints/" + endpointId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeSecretPrefix").value("whsec_112233"))
                .andExpect(content().string(not(containsString("whsec_11223344556677889900aabbccddeeff"))));

        // VIEWER RBAC denied on rotate-secret -> 403
        doThrow(new AccessDeniedException("Requires API_INTEGRATION_MANAGE"))
                .when(endpointService).rotateSecret(any(), any(), any(), any());
        mockMvc.perform(post("/api/v1/customer/webhook-endpoints/" + endpointId + "/rotate-secret")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"graceHours\":24}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));

        // Delivery replay with Idempotency-Key conflict -> 409
        when(deliveryService.listDeliveries(any(), any(), any(), any(), any(Integer.class), any(Integer.class)))
                .thenReturn(PagedResponse.from(new PageImpl<>(List.of(new WebhookDeliveryResponse(
                        deliveryId, orgId, UUID.randomUUID(), endpointId,
                        WebhookEventType.PAYMENT_FAILED, WebhookDeliveryStatus.FAILED_PERMANENTLY,
                        7, null, now, 503, WebhookFailureCategory.HTTP_5XX, "HTTP 503", null, 1L, now, now
                )))));
        mockMvc.perform(get("/api/v1/customer/webhook-deliveries")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].eventType").value("payment.failed"));

        doThrow(new WebhookException(WebhookErrorCode.IDEMPOTENCY_CONFLICT, "Idempotency mismatch"))
                .when(deliveryService).replayDelivery(any(), any(), any(), any(), any());
        mockMvc.perform(post("/api/v1/customer/webhook-deliveries/" + deliveryId + "/replay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .header("Idempotency-Key", "rep-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Retry manually\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_CONFLICT"));

        doReturn(new WebhookDeliveryService.ReplayOutcome(new WebhookDeliveryDetailResponse(
                new WebhookDeliveryResponse(deliveryId, orgId, UUID.randomUUID(), endpointId,
                        WebhookEventType.PAYMENT_FAILED, WebhookDeliveryStatus.SUCCEEDED,
                        8, null, now, 200, WebhookFailureCategory.NONE, null, now, 2L, now, now),
                "https://hooks.acme.example/v1", "2026-01", "{\"eventType\":\"payment.failed\"}", List.of(), List.of()
        ), false)).when(deliveryService).replayDelivery(any(), any(), any(), any(), any());
        mockMvc.perform(post("/api/v1/customer/webhook-deliveries/" + deliveryId + "/replay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .header("Idempotency-Key", "rep-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Retry manually\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delivery.status").value("SUCCEEDED"));
    }
}
