package com.meterflow.payments.api;

import com.meterflow.payments.application.MockPaymentSimulationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Strictly gated test/local simulation controller restricted to {@code PLATFORM_ADMIN}
 * and disabled in production configurations unless explicitly opted in.
 */
@RestController
@Validated
@RequestMapping("/api/v1/platform/payments/mock-scenarios")
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
@ConditionalOnProperty(
        name = "meterflow.payments.mock.simulation-endpoint-enabled",
        havingValue = "true",
        matchIfMissing = false
)
@Tag(name = "Platform Mock Payment Simulation", description = "Platform-admin test controls for deterministic MockPaymentProvider outcomes")
@SecurityRequirement(name = "BearerAuth")
public class PlatformMockPaymentController {

    private final MockPaymentSimulationService simulationService;

    public PlatformMockPaymentController(MockPaymentSimulationService simulationService) {
        this.simulationService = simulationService;
    }

    @PostMapping
    @Operation(summary = "Register a deterministic mock provider outcome rule (PLATFORM_ADMIN only)")
    public ResponseEntity<MockPaymentScenarioRuleResponse> createRule(
            @Valid @RequestBody ConfigureMockScenarioRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(simulationService.registerRule(request, httpRequest.getRemoteAddr()));
    }

    @GetMapping
    @Operation(summary = "List active deterministic mock provider scenario rules (PLATFORM_ADMIN only)")
    public ResponseEntity<List<MockPaymentScenarioRuleResponse>> listRules() {
        return ResponseEntity.ok(simulationService.listRules());
    }

    @DeleteMapping("/{ruleId}")
    @Operation(summary = "Delete a specific mock provider scenario rule (PLATFORM_ADMIN only)")
    public ResponseEntity<Void> deleteRule(@PathVariable UUID ruleId) {
        simulationService.deleteRule(ruleId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping
    @Operation(summary = "Clear all mock provider scenario rules and cached provider idempotency entries (PLATFORM_ADMIN only)")
    public ResponseEntity<Void> clearAll() {
        simulationService.clearAll();
        return ResponseEntity.noContent().build();
    }
}
