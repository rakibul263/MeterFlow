package com.meterflow.invoicing.api;

import com.meterflow.invoicing.application.InvoiceLifecycleService;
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

import java.util.List;
import java.util.UUID;

/**
 * Tenant-safe REST API exposing invoice retrieval, lines, single-call calculation explanation trace,
 * audit history, and idempotent DRAFT -> FINALIZED transition.
 */
@RestController
@Validated
@RequestMapping("/api/v1/invoices")
@Tag(name = "Invoices", description = "Draft and finalized invoices, traceable lines, and tax explanation")
@SecurityRequirement(name = "BearerAuth")
public class InvoiceController {

    private final InvoiceLifecycleService invoiceService;

    public InvoiceController(InvoiceLifecycleService invoiceService) {
        this.invoiceService = invoiceService;
    }

    @GetMapping
    @Operation(summary = "List invoices scoped to the authorized organization")
    public ResponseEntity<PagedResponse<InvoiceResponse>> listInvoices(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID subscriptionId,
            @RequestParam(required = false) InvoiceStatus status,
            @RequestParam(required = false) UUID billingRunId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(invoiceService.listInvoices(
                organizationIdHeader, customerId, subscriptionId, status, billingRunId, page, size));
    }

    @GetMapping("/{invoiceId}")
    @Operation(summary = "Retrieve a single invoice header")
    public ResponseEntity<InvoiceResponse> getInvoice(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID invoiceId
    ) {
        return ResponseEntity.ok(invoiceService.getInvoice(organizationIdHeader, invoiceId));
    }

    @GetMapping("/{invoiceId}/lines")
    @Operation(summary = "List traceable line items for an invoice")
    public ResponseEntity<List<InvoiceLineResponse>> listInvoiceLines(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID invoiceId
    ) {
        return ResponseEntity.ok(invoiceService.listLines(organizationIdHeader, invoiceId));
    }

    @GetMapping("/{invoiceId}/trace")
    @Operation(summary = "Retrieve complete single-call calculation trace linking pricing, usage aggregations, proration, and tax")
    public ResponseEntity<InvoiceTraceResponse> getInvoiceTrace(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID invoiceId
    ) {
        return ResponseEntity.ok(invoiceService.getInvoiceTrace(organizationIdHeader, invoiceId));
    }

    @GetMapping("/{invoiceId}/history")
    @Operation(summary = "List immutable audit history for an invoice")
    public ResponseEntity<PagedResponse<InvoiceHistoryResponse>> getInvoiceHistory(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID invoiceId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(invoiceService.getHistory(organizationIdHeader, invoiceId, page, size));
    }

    @PostMapping("/{invoiceId}/finalize")
    @Operation(summary = "Atomically validate, number, freeze, and publish a DRAFT invoice")
    public ResponseEntity<InvoiceResponse> finalizeInvoice(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID invoiceId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) @Valid FinalizeInvoiceRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(invoiceService.finalizeInvoice(
                organizationIdHeader, invoiceId, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }
}
