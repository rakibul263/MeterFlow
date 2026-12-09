package com.meterflow.credits.api;

import com.meterflow.credits.application.CreditNoteService;
import com.meterflow.credits.application.CreditReversalAndRefundService;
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
@Tag(name = "Credit Notes & Refunds", description = "Immutable invoice correction credit notes, reversals, and refund records")
@SecurityRequirement(name = "BearerAuth")
public class CreditNoteController {

    private final CreditNoteService creditNoteService;
    private final CreditReversalAndRefundService reversalAndRefundService;

    public CreditNoteController(
            CreditNoteService creditNoteService,
            CreditReversalAndRefundService reversalAndRefundService
    ) {
        this.creditNoteService = creditNoteService;
        this.reversalAndRefundService = reversalAndRefundService;
    }

    @PostMapping("/invoices/{invoiceId}/credit-notes")
    @Operation(summary = "Create a draft or pending-approval credit note against a FINALIZED invoice")
    public ResponseEntity<CreditNoteResponse> createCreditNote(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID invoiceId,
            @RequestBody @Valid CreateCreditNoteRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(creditNoteService.createCreditNote(
                organizationIdHeader, invoiceId, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }

    @GetMapping("/credit-notes")
    @Operation(summary = "List organization credit notes with filtering and bounded pagination")
    public ResponseEntity<PagedResponse<CreditNoteResponse>> listCreditNotes(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID invoiceId,
            @RequestParam(required = false) CreditNoteStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(creditNoteService.listCreditNotes(
                organizationIdHeader, customerId, invoiceId, status, page, size));
    }

    @GetMapping("/credit-notes/{creditNoteId}")
    @Operation(summary = "Retrieve a single credit note with line breakdown")
    public ResponseEntity<CreditNoteResponse> getCreditNote(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID creditNoteId
    ) {
        return ResponseEntity.ok(creditNoteService.getCreditNote(organizationIdHeader, creditNoteId));
    }

    @PostMapping("/credit-notes/{creditNoteId}/submit")
    @Operation(summary = "Submit a DRAFT credit note for approval")
    public ResponseEntity<CreditNoteResponse> submitCreditNote(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID creditNoteId,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(creditNoteService.submitCreditNote(
                organizationIdHeader, creditNoteId, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/credit-notes/{creditNoteId}/approve")
    @Operation(summary = "Approve a DRAFT or PENDING_APPROVAL credit note")
    public ResponseEntity<CreditNoteResponse> approveCreditNote(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID creditNoteId,
            @RequestBody(required = false) @Valid ApproveCreditNoteRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(creditNoteService.approveCreditNote(
                organizationIdHeader, creditNoteId, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/credit-notes/{creditNoteId}/finalize")
    @Operation(summary = "Atomically finalize and number an APPROVED credit note without mutating original invoice")
    public ResponseEntity<CreditNoteResponse> finalizeCreditNote(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID creditNoteId,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(creditNoteService.finalizeCreditNote(
                organizationIdHeader, creditNoteId, idempotencyKey, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/credit-notes/{creditNoteId}/void")
    @Operation(summary = "Void an unfinalized credit note")
    public ResponseEntity<CreditNoteResponse> voidCreditNote(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID creditNoteId,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(creditNoteService.voidCreditNote(
                organizationIdHeader, creditNoteId, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/credit-notes/{creditNoteId}/reverse")
    @Operation(summary = "Issue a compensating reversal against a FINALIZED credit note")
    public ResponseEntity<CreditReversalResponse> reverseCreditNote(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID creditNoteId,
            @RequestBody @Valid ReverseCreditOperationRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(reversalAndRefundService.reverseCreditNote(
                organizationIdHeader, creditNoteId, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/credit-notes/{creditNoteId}/refund-records")
    @Operation(summary = "Record an external refund obligation for a REFUND_ELIGIBLE finalized credit note")
    public ResponseEntity<RefundRecordResponse> createRefundRecord(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID creditNoteId,
            @RequestBody @Valid CreateRefundRecordRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(reversalAndRefundService.createRefundRecord(
                organizationIdHeader, creditNoteId, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }
}
