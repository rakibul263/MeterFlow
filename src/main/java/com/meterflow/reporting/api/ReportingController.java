package com.meterflow.reporting.api;

import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.reporting.application.ReportingQueryService;
import com.meterflow.shared.api.PagedResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/v1/reporting")
@Tag(name = "Reporting & Dashboards", description = "Read-only cross-module operational metrics and customer projections")
@SecurityRequirement(name = "BearerAuth")
public class ReportingController {

    private final ReportingQueryService reportingQueryService;

    public ReportingController(ReportingQueryService reportingQueryService) {
        this.reportingQueryService = reportingQueryService;
    }

    @GetMapping("/admin-overview")
    @Operation(summary = "Retrieve live organization-wide billing, usage, payment, and webhook overview metrics")
    public ResponseEntity<AdminOverviewResponse> getAdminOverview(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader
    ) {
        return ResponseEntity.ok(reportingQueryService.getAdminOverview(organizationIdHeader));
    }

    @GetMapping("/customers")
    @Operation(summary = "Search and paginate tracked billed customers in the active organization")
    public ResponseEntity<PagedResponse<CustomerDirectoryItemResponse>> listCustomers(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String paymentStanding,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(reportingQueryService.listCustomers(
                organizationIdHeader, query, paymentStanding, page, size));
    }

    @GetMapping("/customers/{customerId}")
    @Operation(summary = "Retrieve Customer 360 read summary across subscriptions, invoices, payments, credits, and usage")
    public ResponseEntity<Customer360Response> getCustomer360(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID customerId
    ) {
        return ResponseEntity.ok(reportingQueryService.getCustomer360(organizationIdHeader, customerId));
    }

    @GetMapping("/usage-series")
    @Operation(summary = "Retrieve aggregated historical usage data points across periods and metrics")
    public ResponseEntity<List<UsageSeriesPointResponse>> getUsageSeries(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) String metricCode,
            @RequestParam(required = false) WindowGranularity granularity,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit
    ) {
        return ResponseEntity.ok(reportingQueryService.getUsageSeries(
                organizationIdHeader, customerId, metricCode, granularity, limit));
    }

    @GetMapping("/customer-overview")
    @Operation(summary = "Retrieve self-service Customer Portal overview snapshot")
    public ResponseEntity<CustomerPortalOverviewResponse> getCustomerOverview(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId
    ) {
        return ResponseEntity.ok(reportingQueryService.getCustomerPortalOverview(organizationIdHeader, customerId));
    }
}
