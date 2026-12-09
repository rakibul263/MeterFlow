package com.meterflow;

import com.meterflow.invoicing.api.BillingRunController;
import com.meterflow.invoicing.api.BillingRunResponse;
import com.meterflow.invoicing.api.BillingRunStatus;
import com.meterflow.invoicing.api.InvoiceController;
import com.meterflow.invoicing.api.InvoiceLineResponse;
import com.meterflow.invoicing.api.InvoiceLineType;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.invoicing.api.InvoiceTraceResponse;
import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.invoicing.api.TaxCategoryScope;
import com.meterflow.invoicing.api.TaxRuleController;
import com.meterflow.invoicing.api.TaxRuleResponse;
import com.meterflow.invoicing.api.TaxType;
import com.meterflow.invoicing.application.BillingRunService;
import com.meterflow.invoicing.application.InvoiceLifecycleService;
import com.meterflow.invoicing.application.TaxRuleService;
import com.meterflow.invoicing.domain.InvoicingErrorCode;
import com.meterflow.invoicing.domain.InvoicingException;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.config.MeterFlowObservabilityProperties;
import com.meterflow.shared.config.MeterFlowSecurityProperties;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.exception.GlobalExceptionHandler;
import com.meterflow.shared.exception.ProblemDetailFactory;
import com.meterflow.shared.infrastructure.JdbcCommandIdempotencyService;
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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WebMvc slice tests covering Phase 7 Billing Run, Tax Rule, and Invoice REST endpoints,
 * bean validation, RFC 9457 error handling, idempotency conflicts, immutability errors, and RBAC.
 */
@WebMvcTest(controllers = {TaxRuleController.class, BillingRunController.class, InvoiceController.class})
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
class InvoicingControllerSliceTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TaxRuleService taxRuleService;

    @MockitoBean
    private BillingRunService billingRunService;

    @MockitoBean
    private InvoiceLifecycleService invoiceService;

    @MockitoBean
    private AccessTokenAuthenticator tokenAuthenticator;

    @Test
    void rejectsUnauthenticatedRequestsToBillingInvoiceAndTaxEndpoints() throws Exception {
        mockMvc.perform(get("/api/v1/invoices"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(post("/api/v1/billing-runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/tax-rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void enforcesValidationIdempotencyImmutabilityRbacAndTraceSerialization() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID ruleId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        UUID subId = UUID.randomUUID();
        UUID periodId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID verId = UUID.randomUUID();
        Instant now = Instant.parse("2026-05-01T00:00:00Z");

        when(tokenAuthenticator.authenticateBearerToken("token"))
                .thenReturn(Optional.of(new AuthenticatedActor(userId, "billing@acme.io", PlatformRole.USER)));

        // Tax rule validation failure (ratePercent > 100 & blank name)
        mockMvc.perform(post("/api/v1/tax-rules")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "VAT",
                                  "name": "",
                                  "taxType": "VAT",
                                  "ratePercent": 150.0,
                                  "effectiveFrom": "2026-01-01T00:00:00Z"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // Happy create tax rule 201
        when(taxRuleService.createTaxRule(any(), any(), any())).thenReturn(
                new TaxRuleResponse(ruleId, orgId, "BD_VAT", "VAT 15%", null, TaxType.VAT,
                        new BigDecimal("15.0000"), TaxCalculationMode.EXCLUSIVE, TaxCategoryScope.ALL,
                        1, now, null, true, 0L, now, now));
        mockMvc.perform(post("/api/v1/tax-rules")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "BD_VAT",
                                  "name": "VAT 15%",
                                  "taxType": "VAT",
                                  "ratePercent": 15.0,
                                  "effectiveFrom": "2026-01-01T00:00:00Z"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("BD_VAT"));

        // Pagination > 100 rejected
        mockMvc.perform(get("/api/v1/invoices?size=101")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // Happy billing run 201
        when(billingRunService.triggerBillingRun(any(), any(), any(), any())).thenReturn(
                new BillingRunResponse(runId, orgId, null, null, now, null, null, false, 10L,
                        BillingRunStatus.COMPLETED, 5, 5, 5, 0, 5, 0, null, "billing@acme.io",
                        now, now, 0L, now, now));
        mockMvc.perform(post("/api/v1/billing-runs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                        .header("Idempotency-Key", "run-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // Idempotency conflict 409 on billing run
        doThrow(new JdbcCommandIdempotencyService.CommandIdempotencyConflictException("Mismatch"))
                .when(billingRunService).triggerBillingRun(any(), any(), any(), any());
        mockMvc.perform(post("/api/v1/billing-runs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                        .header("Idempotency-Key", "run-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_CONFLICT"));

        // Finalize 409 INVOICE_IMMUTABLE
        doThrow(new InvoicingException(InvoicingErrorCode.INVOICE_IMMUTABLE, "Finalized invoice is immutable"))
                .when(invoiceService).finalizeInvoice(any(), any(), any(), any(), any());
        mockMvc.perform(post("/api/v1/invoices/{id}/finalize", invId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("INVOICE_IMMUTABLE"));

        // RBAC Forbidden 403
        doThrow(new AccessDeniedException("Role VIEWER lacks BILLING_MANAGE"))
                .when(billingRunService).retryOrRestartBillingRun(any(), any(), any());
        mockMvc.perform(post("/api/v1/billing-runs/{id}/retry", runId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));

        // Trace endpoint returns complete line breakdown & list endpoint returns PagedResponse.content
        InvoiceResponse invResp = new InvoiceResponse(
                invId, "INV-2026-000001", orgId, custId, subId, periodId, runId, planId, verId, null,
                CurrencyCode.BDT, InvoiceStatus.FINALIZED, now.minusSeconds(86400), now, now, now.plusSeconds(1209600),
                new BigDecimal("1000.00"), BigDecimal.ZERO, new BigDecimal("150.00"), new BigDecimal("1150.00"),
                "HALF_EVEN", now, 1L, now, now);
        when(invoiceService.listInvoices(any(), any(), any(), any(), any(), any(int.class), any(int.class)))
                .thenReturn(new PagedResponse<>(List.of(invResp), new PagedResponse.PageMetadata(0, 20, 1L, 1, false, false)));
        mockMvc.perform(get("/api/v1/invoices")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].invoiceNumber").value("INV-2026-000001"));

        when(invoiceService.getInvoiceTrace(any(), any())).thenReturn(
                new InvoiceTraceResponse(invResp, List.of(
                        new InvoiceLineResponse(UUID.randomUUID(), invId, 1, InvoiceLineType.USAGE_CHARGE, "API Calls",
                                UUID.randomUUID(), "API_CALLS", UUID.randomUUID(), verId, null, null,
                                UUID.randomUUID(), 1L, null, new BigDecimal("1000"), BigDecimal.ZERO,
                                new BigDecimal("1000"), new BigDecimal("1.00"), new BigDecimal("1000.00"),
                                true, BigDecimal.ZERO, new BigDecimal("1000.00"), CurrencyCode.BDT, Map.of())),
                        List.of(), null, Map.of("grandTotalAmount", 1150.0)));
        mockMvc.perform(get("/api/v1/invoices/{id}/trace", invId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invoice.grandTotalAmount").value(1150.0))
                .andExpect(jsonPath("$.lines[0].lineType").value("USAGE_CHARGE"));
    }
}
