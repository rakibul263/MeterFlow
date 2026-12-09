package com.meterflow.metering.api;

import com.meterflow.metering.application.MetricCatalogueService;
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
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * REST API endpoints managing organization-scoped billable metric definitions and filters.
 */
@RestController
@Validated
@RequestMapping("/api/v1/metrics")
@Tag(name = "Billable Metrics", description = "Billable metric catalogue and filter configuration")
@SecurityRequirement(name = "BearerAuth")
public class MetricCatalogueController {

    private final MetricCatalogueService metricCatalogueService;

    public MetricCatalogueController(MetricCatalogueService metricCatalogueService) {
        this.metricCatalogueService = metricCatalogueService;
    }

    @PostMapping
    @Operation(summary = "Create a configurable billable metric for the authorized organization")
    public ResponseEntity<MetricResponse> createMetric(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @Valid @RequestBody CreateMetricRequest request,
            HttpServletRequest httpRequest
    ) {
        MetricResponse created = metricCatalogueService.createMetric(
                organizationIdHeader, request, httpRequest.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    @Operation(summary = "List billable metrics belonging to the authorized organization")
    public ResponseEntity<PagedResponse<MetricResponse>> listMetrics(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) MetricStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(metricCatalogueService.listMetrics(organizationIdHeader, status, page, size));
    }

    @GetMapping("/{metricId}")
    @Operation(summary = "Retrieve a billable metric by identifier")
    public ResponseEntity<MetricResponse> getMetric(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID metricId
    ) {
        return ResponseEntity.ok(metricCatalogueService.getMetric(organizationIdHeader, metricId));
    }

    @PatchMapping("/{metricId}")
    @Operation(summary = "Update billable metric metadata, property configuration, or filters")
    public ResponseEntity<MetricResponse> updateMetricPatch(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID metricId,
            @Valid @RequestBody UpdateMetricRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(metricCatalogueService.updateMetric(
                organizationIdHeader, metricId, request, httpRequest.getRemoteAddr()));
    }

    @PutMapping("/{metricId}")
    @Operation(summary = "Update billable metric metadata, property configuration, or filters (PUT alias)")
    public ResponseEntity<MetricResponse> updateMetricPut(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID metricId,
            @Valid @RequestBody UpdateMetricRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(metricCatalogueService.updateMetric(
                organizationIdHeader, metricId, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/{metricId}/archive")
    @Operation(summary = "Archive a billable metric without hard-deleting historical usage events")
    public ResponseEntity<MetricResponse> archiveMetric(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID metricId,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(metricCatalogueService.archiveMetric(
                organizationIdHeader, metricId, httpRequest.getRemoteAddr()));
    }
}

