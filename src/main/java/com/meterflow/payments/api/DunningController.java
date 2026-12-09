package com.meterflow.payments.api;

import com.meterflow.payments.application.DunningService;
import com.meterflow.shared.api.PagedResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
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

import java.util.UUID;

/**
 * Tenant-isolated REST API managing Day 1/3/7 dunning records, retry execution sweeps,
 * write-offs, and customer payment account standing/reactivation.
 */
@RestController
@Validated
@RequestMapping("/api/v1")
@Tag(name = "Dunning & Account Standing", description = "Dunning retry schedules, suspensions, reactivations, and customer payment standing")
@SecurityRequirement(name = "BearerAuth")
public class DunningController {

    private final DunningService dunningService;

    public DunningController(DunningService dunningService) {
        this.dunningService = dunningService;
    }

    @GetMapping("/dunning")
    @Operation(summary = "List dunning records, scheduled retries, and audit history for the organization")
    public ResponseEntity<PagedResponse<DunningRecordResponse>> listDunning(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID invoiceId,
            @RequestParam(required = false) DunningState state,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(dunningService.listDunningRecords(
                organizationIdHeader, customerId, invoiceId, state, page, size));
    }

    @GetMapping("/dunning/{dunningId}")
    @Operation(summary = "Retrieve detailed dunning state, Day 1/3/7 retry rows, and history")
    public ResponseEntity<DunningRecordResponse> getDunning(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID dunningId
    ) {
        return ResponseEntity.ok(dunningService.getDunningRecord(organizationIdHeader, dunningId));
    }

    @PostMapping("/dunning/{dunningId}/write-off")
    @Operation(summary = "Write off an uncollectible dunning record and reconcile customer payment standing")
    public ResponseEntity<DunningRecordResponse> writeOffDunning(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID dunningId,
            @Valid @RequestBody WriteOffDunningRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(dunningService.writeOffDunning(
                organizationIdHeader, dunningId, request.reason(), httpRequest.getRemoteAddr()));
    }

    @PostMapping("/dunning/run-due-retries")
    @Operation(summary = "Trigger bounded execution of due SCHEDULED dunning retries for the active organization")
    public ResponseEntity<DunningBatchResultResponse> runDueRetries(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader
    ) {
        return ResponseEntity.ok(dunningService.runDueRetriesForTenant(organizationIdHeader));
    }

    @GetMapping("/customers/{customerId}/payment-account")
    @Operation(summary = "Retrieve customer payment standing (ACTIVE/PAST_DUE/SUSPENDED) and status transition history")
    public ResponseEntity<CustomerPaymentAccountResponse> getCustomerPaymentAccount(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID customerId
    ) {
        return ResponseEntity.ok(dunningService.getCustomerAccount(organizationIdHeader, customerId));
    }

    @PostMapping("/customers/{customerId}/payment-account/hold")
    @Operation(summary = "Place an administrative payment suspension hold on a customer account")
    public ResponseEntity<CustomerPaymentAccountResponse> placeHold(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID customerId,
            @Valid @RequestBody AccountHoldRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(dunningService.placeManualSuspensionHold(
                organizationIdHeader, customerId, request.reason(), httpRequest.getRemoteAddr()));
    }

    @PostMapping("/customers/{customerId}/payment-account/release-hold")
    @Operation(summary = "Release an administrative suspension hold if zero unresolved dunning records block reactivation")
    public ResponseEntity<CustomerPaymentAccountResponse> releaseHold(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID customerId,
            @Valid @RequestBody AccountHoldRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(dunningService.releaseManualSuspensionHold(
                organizationIdHeader, customerId, request.reason(), httpRequest.getRemoteAddr()));
    }
}
