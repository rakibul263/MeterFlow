package com.meterflow.catalogue.api;

import com.meterflow.catalogue.application.PricingCalculationService;
import com.meterflow.shared.api.PagedResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * REST endpoints executing pricing calculations against Phase 4 aggregations
 * and retrieving full explainable calculation breakdowns.
 */
@RestController
@Validated
@RequestMapping("/api/v1/pricing/calculations")
@Tag(name = "Pricing Calculations", description = "Deterministic usage-to-charge calculations and trace inspection")
@SecurityRequirement(name = "BearerAuth")
public class PricingCalculationController {

    private final PricingCalculationService calculationService;

    public PricingCalculationController(PricingCalculationService calculationService) {
        this.calculationService = calculationService;
    }

    @PostMapping
    @Operation(summary = "Calculate and persist explainable charges for a customer window and plan version")
    public ResponseEntity<PricingCalculationTraceResponse> calculate(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @Valid @RequestBody CalculatePricingRequest request,
            HttpServletRequest httpRequest
    ) {
        PricingCalculationTraceResponse created = calculationService.triggerCalculation(
                organizationIdHeader, request, httpRequest.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    @Operation(summary = "List pricing calculations scoped to the authorized organization")
    public ResponseEntity<PagedResponse<PricingCalculationSummaryResponse>> listCalculations(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID pricingPlanVersionId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(calculationService.listCalculations(
                organizationIdHeader, customerId, pricingPlanVersionId, page, size));
    }

    @GetMapping("/{calculationId}")
    @Operation(summary = "Retrieve summary details for a persisted pricing calculation")
    public ResponseEntity<PricingCalculationSummaryResponse> getCalculation(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID calculationId
    ) {
        return ResponseEntity.ok(calculationService.getCalculation(organizationIdHeader, calculationId));
    }

    @GetMapping("/{calculationId}/trace")
    @Operation(summary = "Retrieve full line-by-line calculation breakdown, allowances, tiers, commitments, and rounding")
    public ResponseEntity<PricingCalculationTraceResponse> getCalculationTrace(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID calculationId
    ) {
        return ResponseEntity.ok(calculationService.getCalculationTrace(organizationIdHeader, calculationId));
    }
}
