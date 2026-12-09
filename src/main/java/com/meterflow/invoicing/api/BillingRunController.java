package com.meterflow.invoicing.api;

import com.meterflow.invoicing.application.BillingRunService;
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
 * Admin-restricted Spring Batch billing run trigger, status inspection, and restart/retry endpoints.
 */
@RestController
@Validated
@RequestMapping("/api/v1/billing-runs")
@Tag(name = "Billing Runs", description = "Partitioned Spring Batch billing run execution and restartability")
@SecurityRequirement(name = "BearerAuth")
public class BillingRunController {

    private final BillingRunService billingRunService;

    public BillingRunController(BillingRunService billingRunService) {
        this.billingRunService = billingRunService;
    }

    @PostMapping
    @Operation(summary = "Initiate a partitioned Spring Batch billing run for eligible subscription periods")
    public ResponseEntity<BillingRunResponse> triggerBillingRun(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) @Valid CreateBillingRunRequest request,
            HttpServletRequest httpRequest
    ) {
        CreateBillingRunRequest safeReq = request != null
                ? request
                : new CreateBillingRunRequest(null, null, null, null, null, false);
        BillingRunResponse response = billingRunService.triggerBillingRun(
                organizationIdHeader, idempotencyKey, safeReq, httpRequest.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    @Operation(summary = "List billing runs scoped to the authorized organization")
    public ResponseEntity<PagedResponse<BillingRunResponse>> listBillingRuns(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) BillingRunStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(billingRunService.listBillingRuns(organizationIdHeader, status, page, size));
    }

    @GetMapping("/{runId}")
    @Operation(summary = "Retrieve summary status for a billing run")
    public ResponseEntity<BillingRunResponse> getBillingRun(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID runId
    ) {
        return ResponseEntity.ok(billingRunService.getBillingRun(organizationIdHeader, runId));
    }

    @GetMapping("/{runId}/items")
    @Operation(summary = "List staged subscription period items processed within a billing run")
    public ResponseEntity<PagedResponse<BillingRunItemResponse>> listBillingRunItems(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID runId,
            @RequestParam(required = false) BillingRunItemStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(
                billingRunService.listBillingRunItems(organizationIdHeader, runId, status, page, size));
    }

    @PostMapping("/{runId}/retry")
    @Operation(summary = "Safely restart a failed/stopped billing run or retry failed items without duplicate invoices")
    public ResponseEntity<BillingRunResponse> retryBillingRun(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID runId,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(
                billingRunService.retryOrRestartBillingRun(organizationIdHeader, runId, httpRequest.getRemoteAddr()));
    }
}
