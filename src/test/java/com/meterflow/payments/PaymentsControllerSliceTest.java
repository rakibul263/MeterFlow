package com.meterflow.payments;

import com.meterflow.payments.api.CustomerPaymentAccountResponse;
import com.meterflow.payments.api.CustomerPaymentAccountStatus;
import com.meterflow.payments.api.DunningBatchResultResponse;
import com.meterflow.payments.api.DunningController;
import com.meterflow.payments.api.DunningRecordResponse;
import com.meterflow.payments.api.DunningState;
import com.meterflow.payments.api.InvoicePaymentOverviewResponse;
import com.meterflow.payments.api.InvoicePaymentStatus;
import com.meterflow.payments.api.InvoicePaymentSummaryResponse;
import com.meterflow.payments.api.MockPaymentScenarioRuleResponse;
import com.meterflow.payments.api.PaymentController;
import com.meterflow.payments.api.PaymentInitiationSource;
import com.meterflow.payments.api.PaymentProviderOutcome;
import com.meterflow.payments.api.PaymentResponse;
import com.meterflow.payments.api.PaymentStatus;
import com.meterflow.payments.api.PlatformMockPaymentController;
import com.meterflow.payments.application.DunningService;
import com.meterflow.payments.application.MockPaymentSimulationService;
import com.meterflow.payments.application.PaymentExecutionService;
import com.meterflow.payments.domain.PaymentErrorCode;
import com.meterflow.payments.domain.PaymentException;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.config.MeterFlowObservabilityProperties;
import com.meterflow.shared.config.MeterFlowSecurityProperties;
import com.meterflow.shared.domain.CurrencyCode;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
        PaymentController.class,
        DunningController.class,
        PlatformMockPaymentController.class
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
class PaymentsControllerSliceTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PaymentExecutionService paymentExecutionService;

    @MockitoBean
    private DunningService dunningService;

    @MockitoBean
    private MockPaymentSimulationService simulationService;

    @MockitoBean
    private AccessTokenAuthenticator tokenAuthenticator;

    @Test
    void rejectsUnauthenticatedPaymentAndDunningRequests() throws Exception {
        UUID id = UUID.randomUUID();
        mockMvc.perform(post("/api/v1/payments/invoices/" + id + "/pay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(get("/api/v1/payments"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/dunning"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/customers/" + id + "/payment-account"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/platform/payments/mock-scenarios")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"SUCCEEDED\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void preventsOrdinaryUsersFromAccessingPlatformMockSimulationAndEnforcesRbac() throws Exception {
        AuthenticatedActor tenantUser = new AuthenticatedActor(UUID.randomUUID(), "billing@acme.io", PlatformRole.USER);
        when(tokenAuthenticator.authenticateBearerToken("tenant-token")).thenReturn(Optional.of(tenantUser));

        AuthenticatedActor platformAdmin = new AuthenticatedActor(UUID.randomUUID(), "ops@meterflow.io", PlatformRole.PLATFORM_ADMIN);
        when(tokenAuthenticator.authenticateBearerToken("admin-token")).thenReturn(Optional.of(platformAdmin));

        // Ordinary tenant user (even customer/billing admin) MUST be blocked with 403 on mock simulation control
        mockMvc.perform(post("/api/v1/platform/payments/mock-scenarios")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tenant-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"SUCCEEDED\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));

        mockMvc.perform(get("/api/v1/platform/payments/mock-scenarios")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tenant-token"))
                .andExpect(status().isForbidden());

        // Platform admin succeeds on simulation control
        MockPaymentScenarioRuleResponse createdRule = new MockPaymentScenarioRuleResponse(
                UUID.randomUUID(), UUID.randomUUID(), null, null, 1, PaymentProviderOutcome.DECLINED, "test");
        when(simulationService.registerRule(any(), nullable(String.class))).thenReturn(createdRule);

        mockMvc.perform(post("/api/v1/platform/payments/mock-scenarios")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"DECLINED\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.outcome").value("DECLINED"));

        // Viewer denied write operation -> 403
        UUID invId = UUID.randomUUID();
        when(paymentExecutionService.initiateInvoicePayment(nullable(String.class), eq(invId),
                nullable(String.class), any(), nullable(String.class)))
                .thenThrow(new AccessDeniedException("Missing BILLING_MANAGE"));

        mockMvc.perform(post("/api/v1/payments/invoices/" + invId + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tenant-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":50.00}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void enforcesValidationProblemDetailsAndHappyPathContracts() throws Exception {
        AuthenticatedActor actor = new AuthenticatedActor(UUID.randomUUID(), "owner@acme.io", PlatformRole.USER);
        when(tokenAuthenticator.authenticateBearerToken("owner-token")).thenReturn(Optional.of(actor));

        UUID orgId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        UUID payId = UUID.randomUUID();
        Instant now = Instant.parse("2026-06-15T00:00:00Z");

        // Negative amount fails Bean Validation cleanly with 400
        mockMvc.perform(post("/api/v1/payments/invoices/" + invId + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token")
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":-5.00}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // Happy payment creation (201) + idempotent replay (200)
        PaymentResponse resp = new PaymentResponse(
                payId, orgId, custId, invId, UUID.randomUUID(), CurrencyCode.USD, new BigDecimal("120.00"),
                PaymentStatus.SUCCEEDED, "MOCK_PROVIDER", "mock_tx_123", "tok_****5678",
                PaymentInitiationSource.MANUAL_PORTAL, "key-1", 1, null, null, now, now, 0L, now, now, List.of());

        when(paymentExecutionService.initiateInvoicePayment(
                eq(orgId.toString()), eq(invId), eq("key-1"), any(), nullable(String.class)))
                .thenReturn(new PaymentExecutionService.InitiationResult(resp, false))
                .thenReturn(new PaymentExecutionService.InitiationResult(resp, true));

        mockMvc.perform(post("/api/v1/payments/invoices/" + invId + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token")
                        .header("X-Organization-Id", orgId.toString())
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":120.00,\"paymentMethodToken\":\"tok_visa_5678\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.paymentMethodTokenMasked").value("tok_****5678"));

        mockMvc.perform(post("/api/v1/payments/invoices/" + invId + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token")
                        .header("X-Organization-Id", orgId.toString())
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":120.00,\"paymentMethodToken\":\"tok_visa_5678\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(payId.toString()));

        // Invoice already settled maps to 409 Conflict Problem Details
        UUID settledInv = UUID.randomUUID();
        when(paymentExecutionService.initiateInvoicePayment(
                eq(orgId.toString()), eq(settledInv), nullable(String.class), any(), nullable(String.class)))
                .thenThrow(new PaymentException(PaymentErrorCode.INVOICE_ALREADY_SETTLED, "Already settled"));

        mockMvc.perform(post("/api/v1/payments/invoices/" + settledInv + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token")
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("INVOICE_ALREADY_SETTLED"));

        // Queries & Dunning
        InvoicePaymentSummaryResponse summary = new InvoicePaymentSummaryResponse(
                invId, orgId, custId, UUID.randomUUID(), CurrencyCode.USD,
                new BigDecimal("120.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("120.00"),
                new BigDecimal("120.00"), BigDecimal.ZERO, InvoicePaymentStatus.PAID,
                payId, PaymentStatus.SUCCEEDED, now, now, now);
        when(paymentExecutionService.getInvoicePaymentOverview(orgId.toString(), invId))
                .thenReturn(new InvoicePaymentOverviewResponse(summary, List.of(resp), null));

        mockMvc.perform(get("/api/v1/payments/invoices/" + invId + "/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token")
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.paymentStatus").value("PAID"));

        DunningRecordResponse dunning = new DunningRecordResponse(
                UUID.randomUUID(), orgId, custId, invId, UUID.randomUUID(), payId,
                CurrencyCode.USD, new BigDecimal("120.00"), new BigDecimal("120.00"),
                DunningState.PAST_DUE, 1, now, now.plusSeconds(86400), null, null, null,
                "CARD_DECLINED", "Declined", 0L, now, now, List.of(), List.of());
        when(dunningService.listDunningRecords(eq(orgId.toString()), nullable(UUID.class),
                nullable(UUID.class), nullable(DunningState.class), anyInt(), anyInt()))
                .thenReturn(new PagedResponse<>(
                        List.of(dunning),
                        new PagedResponse.PageMetadata(0, 20, 1L, 1, false, false)
                ));

        mockMvc.perform(get("/api/v1/dunning")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token")
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].state").value("PAST_DUE"));

        when(dunningService.getCustomerAccount(orgId.toString(), custId))
                .thenReturn(new CustomerPaymentAccountResponse(
                        UUID.randomUUID(), orgId, custId, CustomerPaymentAccountStatus.PAST_DUE,
                        1, 0, 1, false, "Declined", now, null, null, now, null, now, List.of()));

        mockMvc.perform(get("/api/v1/customers/" + custId + "/payment-account")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token")
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("PAST_DUE"));

        when(dunningService.runDueRetriesForTenant(orgId.toString()))
                .thenReturn(new DunningBatchResultResponse(1, 1, 0, 1, 0, 0, now));

        mockMvc.perform(post("/api/v1/dunning/run-due-retries")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner-token")
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executedCount").value(1));
    }
}
