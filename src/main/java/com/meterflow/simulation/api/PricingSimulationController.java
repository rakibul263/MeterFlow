package com.meterflow.simulation.api;

import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.simulation.application.PricingSimulationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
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

@RestController
@Validated
@RequestMapping("/api/v1/admin/pricing-simulations")
@Tag(name = "Pricing Simulations", description = "Read-only historical pricing plan comparison simulator")
@SecurityRequirement(name = "BearerAuth")
public class PricingSimulationController {

    private final PricingSimulationService simulationService;

    public PricingSimulationController(PricingSimulationService simulationService) {
        this.simulationService = simulationService;
    }

    @PostMapping
    @Operation(summary = "Run a read-only pricing simulation comparing historical usage under an immutable alternative plan version")
    public ResponseEntity<PricingSimulationResponse> createSimulation(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @Valid @RequestBody CreatePricingSimulationRequest request,
            HttpServletRequest httpRequest
    ) {
        PricingSimulationResponse response = simulationService.createSimulation(
                organizationIdHeader,
                request,
                httpRequest.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    @Operation(summary = "List pricing simulations for the authorized organization")
    public ResponseEntity<PagedResponse<PricingSimulationResponse>> listSimulations(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID originalInvoiceId,
            @RequestParam(required = false) UUID alternativePricingPlanVersionId,
            @RequestParam(required = false) SimulationStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(simulationService.listSimulations(
                organizationIdHeader,
                customerId,
                originalInvoiceId,
                alternativePricingPlanVersionId,
                status,
                page,
                size
        ));
    }

    @GetMapping("/{simulationId}")
    @Operation(summary = "Retrieve a historical pricing simulation with line-by-line rule explainability")
    public ResponseEntity<PricingSimulationResponse> getSimulation(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID simulationId
    ) {
        return ResponseEntity.ok(simulationService.getSimulation(organizationIdHeader, simulationId));
    }

    @PostMapping("/{simulationId}/rerun")
    @Operation(summary = "Re-execute an existing simulation configuration into a new immutable child simulation record")
    public ResponseEntity<PricingSimulationResponse> rerunSimulation(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID simulationId,
            @RequestParam(required = false) @Size(max = 500) String notes,
            HttpServletRequest httpRequest
    ) {
        PricingSimulationResponse response = simulationService.rerunSimulation(
                organizationIdHeader,
                simulationId,
                notes,
                httpRequest.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
