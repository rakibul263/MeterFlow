package com.meterflow.livespend.api;

import com.meterflow.livespend.application.BudgetService;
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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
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
@RequestMapping("/api/v1/customer")
@Tag(name = "Budgets & Alerts", description = "Customer spend budgets, threshold progress, and deduplicated threshold alert history")
@SecurityRequirement(name = "BearerAuth")
public class BudgetController {

    private final BudgetService budgetService;

    public BudgetController(BudgetService budgetService) {
        this.budgetService = budgetService;
    }

    @PostMapping("/budgets")
    @Operation(summary = "Create a configurable customer, subscription, or metric spend budget")
    public ResponseEntity<BudgetResponse> createBudget(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody @Valid CreateBudgetRequest request,
            HttpServletRequest httpRequest
    ) {
        BudgetResponse created = budgetService.createBudget(
                organizationIdHeader, idempotencyKey, request, httpRequest.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/budgets")
    @Operation(summary = "List tenant-scoped budgets")
    public ResponseEntity<PagedResponse<BudgetResponse>> listBudgets(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID subscriptionId,
            @RequestParam(required = false) UUID metricId,
            @RequestParam(required = false) BudgetScope scope,
            @RequestParam(required = false) BudgetStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(budgetService.listBudgets(
                organizationIdHeader, customerId, subscriptionId, metricId, scope, status, page, size));
    }

    @GetMapping("/budgets/{budgetId}")
    @Operation(summary = "Retrieve a single budget definition")
    public ResponseEntity<BudgetResponse> getBudget(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID budgetId
    ) {
        return ResponseEntity.ok(budgetService.getBudget(organizationIdHeader, budgetId));
    }

    @PatchMapping("/budgets/{budgetId}")
    @Operation(summary = "Update a budget amount, name, thresholds, or active status without altering historical alerts")
    public ResponseEntity<BudgetResponse> updateBudget(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID budgetId,
            @RequestBody @Valid UpdateBudgetRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(budgetService.updateBudget(
                organizationIdHeader, budgetId, request, httpRequest.getRemoteAddr()));
    }

    @DeleteMapping("/budgets/{budgetId}")
    @Operation(summary = "Soft-deactivate a customer budget while retaining historical alert records")
    public ResponseEntity<BudgetResponse> deactivateBudget(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID budgetId,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(budgetService.deactivateBudget(
                organizationIdHeader, budgetId, httpRequest.getRemoteAddr()));
    }

    @GetMapping("/budgets/{budgetId}/consumption")
    @Operation(summary = "View live budget consumption, remaining headroom, and 50/80/100% threshold status")
    public ResponseEntity<BudgetConsumptionSummaryResponse> getBudgetConsumption(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID budgetId
    ) {
        return ResponseEntity.ok(budgetService.getBudgetConsumption(organizationIdHeader, budgetId));
    }

    @GetMapping("/budgets/{budgetId}/alerts")
    @Operation(summary = "List historical threshold alert records for a budget")
    public ResponseEntity<PagedResponse<BudgetAlertResponse>> listBudgetAlerts(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID budgetId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(budgetService.listBudgetAlerts(organizationIdHeader, budgetId, page, size));
    }

    @GetMapping("/alerts")
    @Operation(summary = "List paginated threshold alerts across the organization or customer")
    public ResponseEntity<PagedResponse<BudgetAlertResponse>> searchAlerts(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID budgetId,
            @RequestParam(required = false) AlertDeliveryStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(budgetService.searchAlerts(
                organizationIdHeader, customerId, budgetId, status, page, size));
    }
}
