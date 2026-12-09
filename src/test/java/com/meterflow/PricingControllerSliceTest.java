package com.meterflow;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.PricingCalculationController;
import com.meterflow.catalogue.api.PricingCalculationLineResponse;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingPlanController;
import com.meterflow.catalogue.api.PricingPlanResponse;
import com.meterflow.catalogue.api.PricingPlanStatus;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.catalogue.api.PricingValidationResponse;
import com.meterflow.catalogue.application.PricingCalculationService;
import com.meterflow.catalogue.application.PricingCatalogueService;
import com.meterflow.catalogue.domain.CatalogueErrorCode;
import com.meterflow.catalogue.domain.CatalogueException;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.config.MeterFlowObservabilityProperties;
import com.meterflow.shared.config.MeterFlowSecurityProperties;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.CurrencyMismatchException;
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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WebMvc slice tests covering Phase 5 plan configuration, immutability guards,
 * currency error mapping, pagination limits, and calculation traceability endpoints.
 */
@WebMvcTest(controllers = {PricingPlanController.class, PricingCalculationController.class})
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
class PricingControllerSliceTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PricingCatalogueService catalogueService;

    @MockitoBean
    private PricingCalculationService calculationService;

    @MockitoBean
    private AccessTokenAuthenticator tokenAuthenticator;

    @Test
    void rejectsUnauthenticatedRequestsToPricingEndpoints() throws Exception {
        mockMvc.perform(get("/api/v1/pricing-plans"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(post("/api/v1/pricing/calculations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void exposesPricingPlanAndCalculationApisWithRfc9457ErrorMapping() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID calcId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-08T10:00:00Z");

        when(tokenAuthenticator.authenticateBearerToken("token"))
                .thenReturn(Optional.of(new AuthenticatedActor(userId, "billing@acme.dev", PlatformRole.USER)));

        when(catalogueService.createPlan(any(), any(), any()))
                .thenReturn(new PricingPlanResponse(
                        planId, orgId, "PRO_BDT", "Pro BDT", "Pro tier", CurrencyCode.BDT,
                        PricingPlanStatus.ACTIVE, 0L, now, now));

        mockMvc.perform(post("/api/v1/pricing-plans")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "PRO_BDT",
                                  "name": "Pro BDT",
                                  "description": "Pro tier",
                                  "currency": "BDT"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("PRO_BDT"))
                .andExpect(jsonPath("$.currency").value("BDT"));

        // Page size > 100 rejected 400 VALIDATION_FAILED
        mockMvc.perform(get("/api/v1/pricing-plans?size=101")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // Editing published version returns 409 PLAN_VERSION_IMMUTABLE
        when(catalogueService.updateDraftVersion(any(), any(), any(), any(), any()))
                .thenThrow(new CatalogueException(
                        CatalogueErrorCode.PLAN_VERSION_IMMUTABLE,
                        "Published version is immutable"));

        mockMvc.perform(put("/api/v1/pricing-plans/{planId}/versions/{versionId}", planId, versionId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "billingCycle": "MONTHLY",
                                  "components": []
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("PLAN_VERSION_IMMUTABLE"));

        // Validate endpoint
        when(catalogueService.validateVersion(isNull(), any(), any()))
                .thenReturn(new PricingValidationResponse(
                        true, versionId, CurrencyCode.BDT, 1, List.of(BuiltInChargeTypes.FLAT_FEE), "Valid"));
        mockMvc.perform(post("/api/v1/pricing-plans/{planId}/versions/{versionId}/validate", planId, versionId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));

        // Publish endpoint
        when(catalogueService.publishVersion(any(), any(), any(), any(), any()))
                .thenReturn(new PricingPlanVersionResponse(
                        versionId, planId, orgId, "PRO_BDT", "Pro BDT", 1,
                        PricingPlanVersionStatus.PUBLISHED, BillingCycle.MONTHLY, CurrencyCode.BDT,
                        now, now, null, null, List.of()));
        mockMvc.perform(post("/api/v1/pricing-plans/{planId}/versions/{versionId}/publish", planId, versionId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        // Currency mismatch returns 422 CURRENCY_MISMATCH
        when(calculationService.triggerCalculation(any(), any(), any()))
                .thenThrow(new CurrencyMismatchException(CurrencyCode.BDT, CurrencyCode.USD));
        mockMvc.perform(post("/api/v1/pricing/calculations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "pricingPlanVersionId": "%s",
                                  "granularity": "MONTHLY",
                                  "windowStart": "2026-12-01T00:00:00Z",
                                  "windowEnd": "2027-01-01T00:00:00Z",
                                  "expectedCurrency": "USD"
                                }
                                """.formatted(customerId, versionId)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("CURRENCY_MISMATCH"));

        // Trace endpoint returns complete line breakdown
        when(calculationService.getCalculationTrace(isNull(), any()))
                .thenReturn(new PricingCalculationTraceResponse(
                        calcId, orgId, customerId, planId, versionId, "PRO_BDT", "Pro BDT", 1,
                        CurrencyCode.BDT, WindowGranularity.MONTHLY,
                        Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2027-01-01T00:00:00Z"),
                        new BigDecimal("500.00"), new BigDecimal("1000.00"), new BigDecimal("500.00"),
                        new BigDecimal("500.0000"), new BigDecimal("1000.00"), "HALF_EVEN", now,
                        Map.of("currency", "BDT"),
                        List.of(new PricingCalculationLineResponse(
                                UUID.randomUUID(), UUID.randomUUID(), 1, "Platform Fee", BuiltInChargeTypes.FLAT_FEE,
                                null, null, null, null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                                BigDecimal.ZERO, null, null, null, null, List.of(),
                                null, BigDecimal.ZERO, new BigDecimal("500.00"), new BigDecimal("500.00"),
                                CurrencyCode.BDT, "HALF_EVEN", Map.of()))));

        mockMvc.perform(get("/api/v1/pricing/calculations/{calcId}/trace", calcId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.finalTotalAmount").value(1000.0))
                .andExpect(jsonPath("$.commitmentTopUpAmount").value(500.0))
                .andExpect(jsonPath("$.lines[0].chargeType").value("FLAT_FEE"));
    }
}
