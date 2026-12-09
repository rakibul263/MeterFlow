package com.meterflow.metering.api;

import com.meterflow.metering.application.AggregationQueryAndRecomputationService;
import com.meterflow.shared.api.PagedResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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

import java.time.Instant;
import java.util.UUID;

/**
 * REST endpoints exposing usage aggregation results, source-event traceability,
 * controlled recomputation, reconciliation discrepancy checks, and run status inspection.
 */
@RestController
@Validated
@RequestMapping("/api/v1/usage/aggregations")
@Tag(name = "Usage Aggregations", description = "Usage aggregation results, traceability, and reconciliation")
@SecurityRequirement(name = "BearerAuth")
public class UsageAggregationController {

    private final AggregationQueryAndRecomputationService aggregationService;

    public UsageAggregationController(AggregationQueryAndRecomputationService aggregationService) {
        this.aggregationService = aggregationService;
    }

    @GetMapping
    @Operation(summary = "List usage aggregations scoped to the authorized organization")
    public ResponseEntity<PagedResponse<UsageAggregationResponse>> listAggregations(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID metricId,
            @RequestParam(required = false) WindowGranularity granularity,
            @RequestParam(required = false) Instant windowStartFrom,
            @RequestParam(required = false) Instant windowEndTo,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(aggregationService.listAggregations(
                organizationIdHeader, customerId, metricId, granularity, windowStartFrom, windowEndTo, page, size));
    }

    @GetMapping("/{aggregationId}")
    @Operation(summary = "Retrieve a single usage aggregation result")
    public ResponseEntity<UsageAggregationResponse> getAggregation(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID aggregationId
    ) {
        return ResponseEntity.ok(aggregationService.getAggregation(organizationIdHeader, aggregationId));
    }

    @GetMapping("/{aggregationId}/trace")
    @Operation(summary = "Inspect full audit trace, filter snapshot, revisions, and paginated source events")
    public ResponseEntity<UsageAggregationTraceResponse> getTrace(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID aggregationId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(aggregationService.getAggregationTrace(organizationIdHeader, aggregationId, page, size));
    }

    @PostMapping("/recompute")
    @Operation(summary = "Trigger controlled window recomputation or read-only reconciliation")
    public ResponseEntity<AggregationRunResponse> recompute(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @Valid @RequestBody RecomputeAggregationRequest request
    ) {
        return ResponseEntity.ok(aggregationService.triggerRecompute(organizationIdHeader, request));
    }

    @GetMapping("/runs/{runId}")
    @Operation(summary = "Inspect an aggregation run status and reconciliation mismatch report")
    public ResponseEntity<AggregationRunResponse> getRun(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID runId
    ) {
        return ResponseEntity.ok(aggregationService.getRun(organizationIdHeader, runId));
    }
}
