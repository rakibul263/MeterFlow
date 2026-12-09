package com.meterflow.simulation;

import com.meterflow.metering.api.WindowGranularity;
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
import com.meterflow.simulation.api.PricingSimulationController;
import com.meterflow.simulation.api.PricingSimulationResponse;
import com.meterflow.simulation.api.SimulationComparisonBasis;
import com.meterflow.simulation.api.SimulationStatus;
import com.meterflow.simulation.application.PricingSimulationService;
import com.meterflow.simulation.domain.SimulationErrorCode;
import com.meterflow.simulation.domain.SimulationException;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = PricingSimulationController.class)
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
class PricingSimulationControllerSliceTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private PricingSimulationService simulationService;
    @MockitoBean private AccessTokenAuthenticator tokenAuthenticator;

    @Test
    void enforcesAuthRbacValidationAndSimulationExecutionContracts() throws Exception {
        mockMvc.perform(get("/api/v1/admin/pricing-simulations"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));

        UUID userId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID simId = UUID.randomUUID();
        UUID altVerId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        Instant pStart = Instant.parse("2026-09-01T00:00:00Z");
        Instant pEnd = Instant.parse("2026-10-01T00:00:00Z");
        Instant now = Instant.parse("2026-10-05T12:00:00Z");

        when(tokenAuthenticator.authenticateBearerToken("admin-token"))
                .thenReturn(Optional.of(new AuthenticatedActor(userId, "billing@acme.io", PlatformRole.USER)));

        // Validation error when alternativePricingPlanVersionId missing
        mockMvc.perform(post("/api/v1/admin/pricing-simulations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // Non-billing member rejected -> 403 ACCESS_DENIED
        doThrow(new AccessDeniedException("Requires BILLING_MANAGE"))
                .when(simulationService).listSimulations(any(), any(), any(), any(), any(), any(Integer.class), any(Integer.class));
        mockMvc.perform(get("/api/v1/admin/pricing-simulations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));

        // Currency mismatch mapped cleanly to 422 Problem Detail
        doThrow(new SimulationException(SimulationErrorCode.CURRENCY_MISMATCH, "USD vs BDT"))
                .when(simulationService).createSimulation(any(), any(), any());
        mockMvc.perform(post("/api/v1/admin/pricing-simulations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "originalInvoiceId": "%s",
                                  "alternativePricingPlanVersionId": "%s"
                                }
                                """.formatted(invId, altVerId)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("CURRENCY_MISMATCH"));

        PricingSimulationResponse sample = new PricingSimulationResponse(
                simId, orgId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), invId, null,
                pStart, pEnd, WindowGranularity.MONTHLY, UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), altVerId, CurrencyCode.USD,
                SimulationComparisonBasis.TAX_INCLUSIVE_COMPARABLE, true, false, Map.of(),
                new BigDecimal("100.0000"), new BigDecimal("50.0000"), new BigDecimal("150.0000"),
                new BigDecimal("22.5000"), BigDecimal.ZERO, new BigDecimal("172.5000"),
                new BigDecimal("50.0000"), new BigDecimal("90.0000"), new BigDecimal("140.0000"),
                new BigDecimal("21.0000"), new BigDecimal("161.0000"),
                new BigDecimal("-11.5000"), new BigDecimal("-6.6667"),
                "v1", SimulationStatus.COMPLETED, null, Map.of(), "Growth comparison",
                userId, "billing@acme.io", now, now, List.of()
        );
        doReturn(sample).when(simulationService).createSimulation(any(), any(), any());
        doReturn(sample).when(simulationService).getSimulation(any(), any());
        doReturn(PagedResponse.from(new PageImpl<>(List.of(sample))))
                .when(simulationService).listSimulations(any(), any(), any(), any(), any(), any(Integer.class), any(Integer.class));

        mockMvc.perform(post("/api/v1/admin/pricing-simulations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "originalInvoiceId": "%s",
                                  "alternativePricingPlanVersionId": "%s"
                                }
                                """.formatted(invId, altVerId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.differenceAmount").value(-11.5))
                .andExpect(jsonPath("$.differencePercentage").value(-6.6667));

        mockMvc.perform(get("/api/v1/admin/pricing-simulations/" + simId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        PricingSimulationResponse child = new PricingSimulationResponse(
                UUID.randomUUID(), sample.organizationId(), sample.customerId(), sample.subscriptionId(),
                sample.subscriptionPeriodId(), sample.originalInvoiceId(), simId,
                sample.billingPeriodStart(), sample.billingPeriodEnd(), sample.granularity(),
                sample.originalPlanId(), sample.originalPlanVersionId(), sample.alternativePlanId(),
                sample.alternativePlanVersionId(), sample.currency(), sample.comparisonBasis(),
                sample.taxComparable(), sample.revisionDriftDetected(), sample.sourceAggregationRevisions(),
                sample.originalUsageAmount(), sample.originalRecurringAmount(), sample.originalComparableSubtotal(),
                sample.originalTaxAmount(), sample.originalProrationExcluded(), sample.originalInvoiceGrandTotal(),
                sample.simulatedUsageAmount(), sample.simulatedRecurringAmount(), sample.simulatedComparableSubtotal(),
                sample.simulatedTaxAmount(), sample.simulatedTotalComparable(),
                sample.differenceAmount(), sample.differencePercentage(), sample.calculationEngineVersion(),
                sample.status(), null, sample.explanationSummary(), "Re-check", userId, "billing@acme.io", now, now, List.of()
        );
        when(simulationService.rerunSimulation(any(), any(), any(), any())).thenReturn(child);

        mockMvc.perform(post("/api/v1/admin/pricing-simulations/" + simId + "/rerun?notes=Re-check")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parentSimulationId").value(simId.toString()));
    }
}
