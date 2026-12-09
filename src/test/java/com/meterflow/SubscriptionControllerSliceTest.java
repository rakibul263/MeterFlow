package com.meterflow;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.config.MeterFlowObservabilityProperties;
import com.meterflow.shared.config.MeterFlowSecurityProperties;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.CurrencyMismatchException;
import com.meterflow.shared.exception.GlobalExceptionHandler;
import com.meterflow.shared.exception.ProblemDetailFactory;
import com.meterflow.shared.infrastructure.JdbcCommandIdempotencyService;
import com.meterflow.shared.logging.CorrelationIdFilter;
import com.meterflow.shared.security.AccessTokenAuthenticator;
import com.meterflow.shared.security.JwtAuthenticationFilter;
import com.meterflow.shared.security.RestAccessDeniedHandler;
import com.meterflow.shared.security.RestAuthenticationEntryPoint;
import com.meterflow.shared.security.SecurityConfig;
import com.meterflow.subscription.api.ChangeTiming;
import com.meterflow.subscription.api.ProrationAdjustmentResponse;
import com.meterflow.subscription.api.SubscriptionChangeResponse;
import com.meterflow.subscription.api.SubscriptionChangeStatus;
import com.meterflow.subscription.api.SubscriptionChangeType;
import com.meterflow.subscription.api.SubscriptionController;
import com.meterflow.subscription.api.SubscriptionHistoryEventType;
import com.meterflow.subscription.api.SubscriptionHistoryResponse;
import com.meterflow.subscription.api.SubscriptionResponse;
import com.meterflow.subscription.api.SubscriptionStatus;
import com.meterflow.subscription.application.SubscriptionManagementService;
import com.meterflow.subscription.domain.SubscriptionErrorCode;
import com.meterflow.subscription.domain.SubscriptionException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WebMvc slice tests covering Phase 6 Subscription REST API authentication, authorization,
 * bean validation, RFC 9457 error mapping, and lifecycle endpoints.
 */
@WebMvcTest(controllers = SubscriptionController.class)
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
class SubscriptionControllerSliceTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SubscriptionManagementService subscriptionService;

    @MockitoBean
    private AccessTokenAuthenticator tokenAuthenticator;

    @Test
    void rejectsUnauthenticatedRequests() throws Exception {
        mockMvc.perform(get("/api/v1/subscriptions"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(post("/api/v1/subscriptions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void mapsValidationIdempotencyStateTransitionCurrencyAndRbAcErrorsToRfc9457() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID verId = UUID.randomUUID();
        UUID subId = UUID.randomUUID();
        UUID changeId = UUID.randomUUID();
        Instant now = Instant.parse("2026-04-01T00:00:00Z");

        when(tokenAuthenticator.authenticateBearerToken("token"))
                .thenReturn(Optional.of(new AuthenticatedActor(userId, "billing@acme.io", PlatformRole.USER)));

        // Validation error (missing required customerId & seatCount < 1)
        mockMvc.perform(post("/api/v1/subscriptions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "seatCount": 0 }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // Page size > 100 rejected 400
        mockMvc.perform(get("/api/v1/subscriptions?size=101")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // Happy create 201 CREATED
        SubscriptionResponse activeResp = new SubscriptionResponse(
                subId, orgId, customerId, planId, verId, CurrencyCode.BDT, BillingCycle.MONTHLY,
                SubscriptionStatus.ACTIVE, 2, true, 1, now, now, now.plusSeconds(2592000),
                now.plusSeconds(2592000), null, null, false, true, false,
                null, null, null, null, null, 0L, now, now);
        when(subscriptionService.createSubscription(any(), any(), any(), any())).thenReturn(activeResp);

        mockMvc.perform(post("/api/v1/subscriptions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                        .header("Idempotency-Key", "sub-create-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "pricingPlanVersionId": "%s",
                                  "seatCount": 2
                                }
                                """.formatted(customerId, verId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.currency").value("BDT"));

        // Currency mismatch 422
        doThrow(new CurrencyMismatchException(CurrencyCode.BDT, CurrencyCode.USD))
                .when(subscriptionService).createSubscription(any(), any(), any(), any());
        mockMvc.perform(post("/api/v1/subscriptions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "pricingPlanVersionId": "%s",
                                  "expectedCurrency": "USD"
                                }
                                """.formatted(customerId, verId)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("CURRENCY_MISMATCH"));

        // Idempotency conflict 409
        doThrow(new JdbcCommandIdempotencyService.CommandIdempotencyConflictException("Payload mismatch"))
                .when(subscriptionService).createSubscription(any(), any(), any(), any());
        mockMvc.perform(post("/api/v1/subscriptions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                        .header("Idempotency-Key", "sub-create-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "pricingPlanVersionId": "%s"
                                }
                                """.formatted(customerId, verId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_CONFLICT"));

        // Invalid transition 409 on pause
        when(subscriptionService.pauseSubscription(any(), any(), any(), any(), any()))
                .thenThrow(new SubscriptionException(SubscriptionErrorCode.INVALID_STATE_TRANSITION, "Already cancelled"));
        mockMvc.perform(post("/api/v1/subscriptions/{id}/pause", subId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("INVALID_STATE_TRANSITION"));

        // RBAC Forbidden 403
        when(subscriptionService.cancelSubscription(any(), any(), any(), any(), any()))
                .thenThrow(new AccessDeniedException("Role DEVELOPER lacks BILLING_MANAGE"));
        mockMvc.perform(post("/api/v1/subscriptions/{id}/cancel", subId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "timing": "IMMEDIATE" }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));

        // Immediate plan change & proration response
        UUID newVerId = UUID.randomUUID();
        ProrationAdjustmentResponse proration = new ProrationAdjustmentResponse(
                UUID.randomUUID(), orgId, subId, changeId, verId, newVerId, CurrencyCode.BDT,
                new BigDecimal("500.00"), new BigDecimal("1500.00"), now, now.plusSeconds(2592000), now,
                1296000L, 2592000L, new BigDecimal("0.500000000000"),
                new BigDecimal("250.00"), new BigDecimal("750.00"), new BigDecimal("500.00"),
                "HALF_EVEN", now, Map.of("currency", "BDT"));
        when(subscriptionService.requestPlanChange(any(), any(), any(), any(), any()))
                .thenReturn(new SubscriptionChangeResponse(
                        changeId, orgId, subId, SubscriptionChangeType.PLAN_UPGRADE,
                        ChangeTiming.IMMEDIATE, SubscriptionChangeStatus.APPLIED,
                        planId, verId, planId, newVerId, 1, 2, now, now, "Upgrade", "billing@acme.io", proration, now));
        mockMvc.perform(post("/api/v1/subscriptions/{id}/changes", subId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetPlanVersionId": "%s",
                                  "timing": "IMMEDIATE",
                                  "targetSeatCount": 2
                                }
                                """.formatted(newVerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.prorationAdjustment.netAdjustmentAmount").value(500.0));

        // Cancel scheduled change & history endpoints
        when(subscriptionService.cancelScheduledChange(any(), any(), any(), any()))
                .thenReturn(new SubscriptionChangeResponse(
                        changeId, orgId, subId, SubscriptionChangeType.PLAN_DOWNGRADE,
                        ChangeTiming.END_OF_PERIOD, SubscriptionChangeStatus.CANCELLED,
                        planId, verId, planId, newVerId, 2, 1, now, null, "Revert", "billing@acme.io", null, now));
        mockMvc.perform(delete("/api/v1/subscriptions/{id}/changes/{cid}", subId, changeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        when(subscriptionService.getHistory(any(), any(), any(int.class), any(int.class)))
                .thenReturn(new PagedResponse<>(
                        List.of(new SubscriptionHistoryResponse(
                                UUID.randomUUID(), orgId, subId, SubscriptionHistoryEventType.CREATED,
                                null, SubscriptionStatus.ACTIVE, null, verId, now, userId, "billing@acme.io",
                                "Provisioned", Map.of(), now)),
                        new PagedResponse.PageMetadata(0, 20, 1L, 1, false, false)));
        mockMvc.perform(get("/api/v1/subscriptions/{id}/history", subId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].eventType").value("CREATED"));
    }
}
