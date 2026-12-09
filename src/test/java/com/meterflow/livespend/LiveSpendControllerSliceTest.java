package com.meterflow.livespend;

import com.meterflow.livespend.api.AlertDeliveryStatus;
import com.meterflow.livespend.api.BudgetAlertResponse;
import com.meterflow.livespend.api.BudgetConsumptionSummaryResponse;
import com.meterflow.livespend.api.BudgetController;
import com.meterflow.livespend.api.BudgetPeriodType;
import com.meterflow.livespend.api.BudgetResponse;
import com.meterflow.livespend.api.BudgetScope;
import com.meterflow.livespend.api.BudgetStatus;
import com.meterflow.livespend.api.EstimateFreshnessStatus;
import com.meterflow.livespend.api.LiveSpendController;
import com.meterflow.livespend.api.LiveSpendEstimateResponse;
import com.meterflow.livespend.api.SpendBreakdownResponse;
import com.meterflow.livespend.api.SpendHistoryItemResponse;
import com.meterflow.livespend.application.BudgetService;
import com.meterflow.livespend.application.LiveSpendCalculationService;
import com.meterflow.livespend.domain.LiveSpendErrorCode;
import com.meterflow.livespend.domain.LiveSpendException;
import com.meterflow.notification.api.NotificationController;
import com.meterflow.notification.api.NotificationResponse;
import com.meterflow.notification.application.NotificationService;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.config.MeterFlowObservabilityProperties;
import com.meterflow.shared.config.MeterFlowSecurityProperties;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.exception.GlobalExceptionHandler;
import com.meterflow.shared.exception.ProblemDetailFactory;
import com.meterflow.shared.exception.RateLimitExceededException;
import com.meterflow.shared.logging.CorrelationIdFilter;
import com.meterflow.shared.security.AccessTokenAuthenticator;
import com.meterflow.shared.security.JwtAuthenticationFilter;
import com.meterflow.shared.security.RestAccessDeniedHandler;
import com.meterflow.shared.security.RestAuthenticationEntryPoint;
import com.meterflow.shared.security.SecurityConfig;
import com.meterflow.subscription.api.SubscriptionStatus;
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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
        LiveSpendController.class,
        BudgetController.class,
        NotificationController.class
})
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
class LiveSpendControllerSliceTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LiveSpendCalculationService liveSpendService;

    @MockitoBean
    private BudgetService budgetService;

    @MockitoBean
    private NotificationService notificationService;

    @MockitoBean
    private AccessTokenAuthenticator tokenAuthenticator;

    @Test
    void rejectsUnauthenticatedRequestsAcrossLiveSpendBudgetAndNotificationEndpoints() throws Exception {
        UUID id = UUID.randomUUID();
        mockMvc.perform(get("/api/v1/customer/spend/current"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(get("/api/v1/customer/budgets/" + id))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/customer/budgets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/customer/notifications"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void enforcesValidationRbacIdorRateLimitAndEstimateContracts() throws Exception {
        AuthenticatedActor actor = new AuthenticatedActor(UUID.randomUUID(), "viewer@acme.io", PlatformRole.USER);
        when(tokenAuthenticator.authenticateBearerToken("valid-token")).thenReturn(Optional.of(actor));

        UUID orgId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        UUID subId = UUID.randomUUID();
        UUID budgetId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-09T12:00:00Z");

        LiveSpendEstimateResponse estimate = new LiveSpendEstimateResponse(
                true, "Estimate only notice", orgId, custId, subId, UUID.randomUUID(),
                SubscriptionStatus.ACTIVE, now.minusSeconds(3600), now.plusSeconds(86400),
                CurrencyCode.BDT, UUID.randomUUID(), UUID.randomUUID(), "PRO", "Pro", 1,
                new BigDecimal("1000.00"), new BigDecimal("250.00"), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, new BigDecimal("1250.00"), true, new BigDecimal("187.50"),
                "VAT 15%", List.of(), new BigDecimal("1437.50"),
                new BigDecimal("200.00"), new BigDecimal("200.00"), new BigDecimal("1237.50"),
                new BigDecimal("2000.00"), new BigDecimal("1250.00"), new BigDecimal("750.00"), new BigDecimal("62.5000"),
                List.of(), List.of(), now, true, true, EstimateFreshnessStatus.FRESH, "REDIS"
        );
        when(liveSpendService.getCurrentSpend(nullable(String.class), nullable(UUID.class), nullable(UUID.class)))
                .thenReturn(estimate);

        mockMvc.perform(get("/api/v1/customer/spend/current")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estimate").value(true))
                .andExpect(jsonPath("$.cacheHit").value(true))
                .andExpect(jsonPath("$.estimatedAmountDue").value(1237.50));

        // Pagination bounds check & zero/negative budget amount validation
        mockMvc.perform(get("/api/v1/customer/spend/history?size=500")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        mockMvc.perform(post("/api/v1/customer/budgets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "name": "Zero Budget",
                                  "budgetAmount": 0,
                                  "currency": "BDT"
                                }
                                """.formatted(custId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // RBAC enforcement (VIEWER blocked from mutating budgets)
        when(budgetService.createBudget(any(), any(), any(), any()))
                .thenThrow(new AccessDeniedException("BILLING_MANAGE required"));
        mockMvc.perform(post("/api/v1/customer/budgets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "name": "Monthly Spend",
                                  "budgetAmount": 1000.00,
                                  "currency": "BDT"
                                }
                                """.formatted(custId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));

        // Refresh rate limit -> HTTP 429 + Retry-After header
        when(liveSpendService.refreshCurrentSpend(any(), any(), any(), any()))
                .thenThrow(new RateLimitExceededException(60L, "Too many refreshes"));
        mockMvc.perform(post("/api/v1/customer/spend/refresh")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));

        // Cross-tenant budget / IDOR guard -> 404
        when(budgetService.getBudget(any(), any()))
                .thenThrow(new LiveSpendException(LiveSpendErrorCode.BUDGET_NOT_FOUND, "Budget not found."));
        mockMvc.perform(get("/api/v1/customer/budgets/" + budgetId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("BUDGET_NOT_FOUND"));

        // Currency mismatch -> 422
        when(budgetService.updateBudget(any(), any(), any(), any()))
                .thenThrow(new LiveSpendException(LiveSpendErrorCode.CURRENCY_MISMATCH, "Currency mismatch."));
        mockMvc.perform(patch("/api/v1/customer/budgets/" + budgetId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"budgetAmount\": 500.00}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("CURRENCY_MISMATCH"));

        // Deactivate & Notification read endpoints work cleanly
        BudgetResponse deactivated = new BudgetResponse(
                budgetId, orgId, custId, subId, null, BudgetScope.SUBSCRIPTION, "Cap",
                new BigDecimal("1000.00"), CurrencyCode.BDT, BudgetPeriodType.BILLING_PERIOD,
                List.of(50, 80, 100), false, BudgetStatus.DEACTIVATED, 1L, now, now, now);
        when(budgetService.deactivateBudget(any(), any(), any())).thenReturn(deactivated);
        mockMvc.perform(delete("/api/v1/customer/budgets/" + budgetId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.status").value("DEACTIVATED"));

        NotificationResponse notif = new NotificationResponse(
                UUID.randomUUID(), orgId, custId, UUID.randomUUID(), "BUDGET_THRESHOLD_REACHED",
                "IN_APP", "Budget 80% reached", "Details", Map.of(), "UNREAD", null, now);
        when(notificationService.listCustomerNotifications(any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new PagedResponse<>(List.of(notif),
                        new PagedResponse.PageMetadata(0, 20, 1, 1, false, false)));
        mockMvc.perform(get("/api/v1/customer/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].eventType").value("BUDGET_THRESHOLD_REACHED"));

        SpendBreakdownResponse breakdown = new SpendBreakdownResponse(
                true, "Estimate only notice", orgId, custId, subId, UUID.randomUUID(),
                now.minusSeconds(3600), now.plusSeconds(86400), CurrencyCode.BDT,
                new BigDecimal("1000.00"), new BigDecimal("250.00"), BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("1250.00"),
                List.of(), now, true, false);
        when(liveSpendService.getSpendBreakdown(nullable(String.class), nullable(UUID.class), nullable(UUID.class)))
                .thenReturn(breakdown);
        mockMvc.perform(get("/api/v1/customer/spend/breakdown")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estimate").value(true))
                .andExpect(jsonPath("$.estimatedPreTaxAmount").value(1250.00));

        SpendHistoryItemResponse histItem = new SpendHistoryItemResponse(
                subId, UUID.randomUUID(), now.minusSeconds(7200), now.minusSeconds(3600),
                CurrencyCode.BDT, UUID.randomUUID(), "PRO", 1, "FINALIZED_INVOICE", false,
                UUID.randomUUID(), "INV-2026-000001", new BigDecimal("1000.00"), new BigDecimal("150.00"),
                new BigDecimal("1150.00"), BigDecimal.ZERO, new BigDecimal("1150.00"), now);
        when(liveSpendService.getSpendHistory(nullable(String.class), nullable(UUID.class), nullable(UUID.class), anyInt(), anyInt()))
                .thenReturn(new PagedResponse<>(List.of(histItem),
                        new PagedResponse.PageMetadata(0, 20, 1, 1, false, false)));
        mockMvc.perform(get("/api/v1/customer/spend/history")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].sourceRecordType").value("FINALIZED_INVOICE"));

        BudgetConsumptionSummaryResponse consumption = new BudgetConsumptionSummaryResponse(
                budgetId, "Cap", BudgetScope.SUBSCRIPTION, subId, null,
                new BigDecimal("1000.00"), new BigDecimal("500.00"), new BigDecimal("500.00"),
                new BigDecimal("50.0000"), CurrencyCode.BDT, "SUB:1", "PRE_TAX_ACCRUED_SPEND", List.of());
        when(budgetService.getBudgetConsumption(nullable(String.class), any())).thenReturn(consumption);
        mockMvc.perform(get("/api/v1/customer/budgets/" + budgetId + "/consumption")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consumptionPercentage").value(50.0000));

        BudgetAlertResponse alert = new BudgetAlertResponse(
                UUID.randomUUID(), orgId, custId, budgetId, subId, null, "SUB:1",
                now.minusSeconds(3600), now, 80, new BigDecimal("850.00"),
                new BigDecimal("1000.00"), new BigDecimal("85.0000"), CurrencyCode.BDT,
                AlertDeliveryStatus.PUBLISHED, UUID.randomUUID(), now);
        when(budgetService.searchAlerts(nullable(String.class), nullable(UUID.class), nullable(UUID.class), nullable(AlertDeliveryStatus.class), anyInt(), anyInt()))
                .thenReturn(new PagedResponse<>(List.of(alert),
                        new PagedResponse.PageMetadata(0, 20, 1, 1, false, false)));
        mockMvc.perform(get("/api/v1/customer/alerts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].thresholdPercent").value(80));

        NotificationResponse readNotif = new NotificationResponse(
                notif.id(), orgId, custId, notif.sourceEventId(), "BUDGET_THRESHOLD_REACHED",
                "IN_APP", "Budget 80% reached", "Details", Map.of(), "READ", now, now);
        when(notificationService.markAsRead(nullable(String.class), any())).thenReturn(readNotif);
        mockMvc.perform(post("/api/v1/customer/notifications/" + notif.id() + "/read")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READ"));
    }
}
