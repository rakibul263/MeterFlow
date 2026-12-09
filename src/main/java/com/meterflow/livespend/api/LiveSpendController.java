package com.meterflow.livespend.api;

import com.meterflow.livespend.application.LiveSpendCalculationService;
import com.meterflow.shared.api.PagedResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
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

import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/v1")
@Tag(name = "Live Spend", description = "Customer billing-period live spend estimates, breakdowns, history, and controlled refreshes")
@SecurityRequirement(name = "BearerAuth")
public class LiveSpendController {

    private final LiveSpendCalculationService liveSpendService;

    public LiveSpendController(LiveSpendCalculationService liveSpendService) {
        this.liveSpendService = liveSpendService;
    }

    @GetMapping("/customer/spend/current")
    @Operation(summary = "Retrieve current billing-period spend estimate (non-final estimate)")
    public ResponseEntity<LiveSpendEstimateResponse> getCurrentSpend(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID subscriptionId
    ) {
        return ResponseEntity.ok(liveSpendService.getCurrentSpend(organizationIdHeader, customerId, subscriptionId));
    }

    @GetMapping("/customers/{customerId}/live-spend")
    @Operation(summary = "Retrieve live spend estimate for an organization customer")
    public ResponseEntity<LiveSpendEstimateResponse> getCustomerLiveSpendAlias(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID customerId,
            @RequestParam(required = false) UUID subscriptionId
    ) {
        return ResponseEntity.ok(liveSpendService.getCurrentSpend(organizationIdHeader, customerId, subscriptionId));
    }

    @GetMapping("/customer/spend/breakdown")
    @Operation(summary = "Retrieve usage quantity and estimated charge breakdown by billable metric")
    public ResponseEntity<SpendBreakdownResponse> getSpendBreakdown(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID subscriptionId
    ) {
        return ResponseEntity.ok(liveSpendService.getSpendBreakdown(organizationIdHeader, customerId, subscriptionId));
    }

    @GetMapping("/customer/spend/history")
    @Operation(summary = "List paginated historical period spend summaries (finalized invoices & estimate snapshots)")
    public ResponseEntity<PagedResponse<SpendHistoryItemResponse>> getSpendHistory(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID subscriptionId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(liveSpendService.getSpendHistory(
                organizationIdHeader, customerId, subscriptionId, page, size));
    }

    @PostMapping("/customer/spend/refresh")
    @Operation(summary = "Trigger a rate-limited recalculation of the customer live spend estimate")
    public ResponseEntity<LiveSpendEstimateResponse> refreshSpend(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID subscriptionId,
            @RequestBody(required = false) RefreshSpendRequest request,
            HttpServletRequest httpRequest
    ) {
        UUID resolvedCustomer = request != null && request.customerId() != null ? request.customerId() : customerId;
        UUID resolvedSub = request != null && request.subscriptionId() != null ? request.subscriptionId() : subscriptionId;
        return ResponseEntity.ok(liveSpendService.refreshCurrentSpend(
                organizationIdHeader, resolvedCustomer, resolvedSub, httpRequest.getRemoteAddr()));
    }
}
