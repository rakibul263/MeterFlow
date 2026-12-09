package com.meterflow.credits.api;

import com.meterflow.credits.application.DisputeAndCorrectionService;
import com.meterflow.credits.application.LateEventAdjustmentService;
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

@RestController
@Validated
@RequestMapping("/api/v1")
@Tag(name = "Disputes, Corrections & Late Adjustments", description = "Billing disputes, correction approval workflows, and 72h late-event financial adjustments")
@SecurityRequirement(name = "BearerAuth")
public class DisputeAndCorrectionController {

    private final DisputeAndCorrectionService disputeAndCorrectionService;
    private final LateEventAdjustmentService lateEventAdjustmentService;

    public DisputeAndCorrectionController(
            DisputeAndCorrectionService disputeAndCorrectionService,
            LateEventAdjustmentService lateEventAdjustmentService
    ) {
        this.disputeAndCorrectionService = disputeAndCorrectionService;
        this.lateEventAdjustmentService = lateEventAdjustmentService;
    }

    @PostMapping("/invoices/{invoiceId}/disputes")
    @Operation(summary = "Open a billing dispute on a FINALIZED invoice")
    public ResponseEntity<DisputeResponse> openDispute(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID invoiceId,
            @RequestBody @Valid CreateDisputeRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(disputeAndCorrectionService.openDispute(
                organizationIdHeader, invoiceId, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }

    @GetMapping("/disputes")
    @Operation(summary = "List organization disputes with bounded pagination")
    public ResponseEntity<PagedResponse<DisputeResponse>> listDisputes(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID invoiceId,
            @RequestParam(required = false) DisputeStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(disputeAndCorrectionService.listDisputes(
                organizationIdHeader, customerId, invoiceId, status, page, size));
    }

    @GetMapping("/disputes/{disputeId}")
    @Operation(summary = "Retrieve a single billing dispute")
    public ResponseEntity<DisputeResponse> getDispute(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID disputeId
    ) {
        return ResponseEntity.ok(disputeAndCorrectionService.getDispute(organizationIdHeader, disputeId));
    }

    @GetMapping("/disputes/{disputeId}/history")
    @Operation(summary = "Retrieve immutable audit history for a dispute")
    public ResponseEntity<PagedResponse<DisputeHistoryResponse>> getDisputeHistory(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID disputeId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(disputeAndCorrectionService.getDisputeHistory(
                organizationIdHeader, disputeId, page, size));
    }

    @PostMapping("/disputes/{disputeId}/review")
    @Operation(summary = "Assign reviewer and transition dispute into UNDER_REVIEW")
    public ResponseEntity<DisputeResponse> reviewDispute(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID disputeId,
            @RequestBody(required = false) @Valid ReviewDisputeRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(disputeAndCorrectionService.reviewDispute(
                organizationIdHeader, disputeId, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/disputes/{disputeId}/request-info")
    @Operation(summary = "Request additional evidence from customer (UNDER_REVIEW -> NEEDS_INFORMATION)")
    public ResponseEntity<DisputeResponse> requestInfo(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID disputeId,
            @RequestBody @Valid RespondDisputeRequest request
    ) {
        return ResponseEntity.ok(disputeAndCorrectionService.requestInfoOnDispute(
                organizationIdHeader, disputeId, request));
    }

    @PostMapping("/disputes/{disputeId}/respond")
    @Operation(summary = "Submit requested evidence (NEEDS_INFORMATION -> UNDER_REVIEW)")
    public ResponseEntity<DisputeResponse> respond(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID disputeId,
            @RequestBody @Valid RespondDisputeRequest request
    ) {
        return ResponseEntity.ok(disputeAndCorrectionService.respondToDispute(
                organizationIdHeader, disputeId, request));
    }

    @PostMapping("/disputes/{disputeId}/resolve")
    @Operation(summary = "Resolve a dispute with auditable outcome")
    public ResponseEntity<DisputeResponse> resolveDispute(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID disputeId,
            @RequestBody @Valid ResolveDisputeRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(disputeAndCorrectionService.resolveDispute(
                organizationIdHeader, disputeId, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/disputes/{disputeId}/reject")
    @Operation(summary = "Reject a dispute with auditable explanation")
    public ResponseEntity<DisputeResponse> rejectDispute(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID disputeId,
            @RequestBody @Valid ResolveDisputeRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(disputeAndCorrectionService.rejectDispute(
                organizationIdHeader, disputeId, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/disputes/{disputeId}/close")
    @Operation(summary = "Close a resolved or rejected dispute")
    public ResponseEntity<DisputeResponse> closeDispute(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID disputeId
    ) {
        return ResponseEntity.ok(disputeAndCorrectionService.closeDispute(organizationIdHeader, disputeId));
    }

    @PostMapping("/correction-requests")
    @Operation(summary = "Create a financial correction request targeting an invoice or line scope")
    public ResponseEntity<CorrectionRequestResponse> createCorrectionRequest(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody @Valid CreateCorrectionRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(disputeAndCorrectionService.createCorrectionRequest(
                organizationIdHeader, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }

    @GetMapping("/correction-requests")
    @Operation(summary = "List correction requests with bounded pagination")
    public ResponseEntity<PagedResponse<CorrectionRequestResponse>> listCorrectionRequests(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID invoiceId,
            @RequestParam(required = false) CorrectionRequestStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(disputeAndCorrectionService.listCorrectionRequests(
                organizationIdHeader, customerId, invoiceId, status, page, size));
    }

    @GetMapping("/correction-requests/{requestId}")
    @Operation(summary = "Retrieve a correction request and its approval audit decisions")
    public ResponseEntity<CorrectionRequestResponse> getCorrectionRequest(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID requestId
    ) {
        return ResponseEntity.ok(disputeAndCorrectionService.getCorrectionRequest(organizationIdHeader, requestId));
    }

    @PostMapping("/correction-requests/{requestId}/approve")
    @Operation(summary = "Approve a PENDING_REVIEW correction request")
    public ResponseEntity<CorrectionRequestResponse> approveCorrectionRequest(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID requestId,
            @RequestBody(required = false) @Valid DecisionCorrectionRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(disputeAndCorrectionService.approveCorrectionRequest(
                organizationIdHeader, requestId, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/correction-requests/{requestId}/reject")
    @Operation(summary = "Reject a PENDING_REVIEW correction request")
    public ResponseEntity<CorrectionRequestResponse> rejectCorrectionRequest(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID requestId,
            @RequestBody(required = false) @Valid DecisionCorrectionRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(disputeAndCorrectionService.rejectCorrectionRequest(
                organizationIdHeader, requestId, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/correction-requests/{requestId}/execute")
    @Operation(summary = "Execute an APPROVED correction request into a finalized Credit Note")
    public ResponseEntity<CorrectionRequestResponse> executeCorrectionRequest(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID requestId,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(disputeAndCorrectionService.executeCorrectionRequest(
                organizationIdHeader, requestId, idempotencyKey, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/late-event-adjustments/evaluate")
    @Operation(summary = "Evaluate and idempotently record late-event financial delta against a historical finalized invoice")
    public ResponseEntity<LateEventAdjustmentResponse> evaluateLateEventAdjustment(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody @Valid EvaluateLateEventAdjustmentRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(lateEventAdjustmentService.evaluateAdjustment(
                organizationIdHeader, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }

    @GetMapping("/late-event-adjustments")
    @Operation(summary = "List recorded late-event financial adjustments")
    public ResponseEntity<PagedResponse<LateEventAdjustmentResponse>> listLateAdjustments(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID invoiceId,
            @RequestParam(required = false) LateEventAdjustmentStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(lateEventAdjustmentService.listAdjustments(
                organizationIdHeader, customerId, invoiceId, status, page, size));
    }

    @PostMapping("/late-event-adjustments/{adjustmentId}/settle")
    @Operation(summary = "Settle a DETECTED late-event adjustment (Credit Note or queued next-cycle debit)")
    public ResponseEntity<LateEventAdjustmentResponse> settleLateAdjustment(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID adjustmentId,
            @RequestBody(required = false) @Valid SettleLateEventAdjustmentRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(lateEventAdjustmentService.settleAdjustment(
                organizationIdHeader, adjustmentId, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }
}
