package com.meterflow.payments.api;

import com.meterflow.payments.application.PaymentExecutionService;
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
 * Tenant-isolated REST API for payment initiation against finalized invoices,
 * payment history queries, outstanding balance inspection, and uncertain outcome resolution.
 */
@RestController
@Validated
@RequestMapping("/api/v1/payments")
@Tag(name = "Payments", description = "Invoice payment initiation, settlement balance tracking, and payment attempts")
@SecurityRequirement(name = "BearerAuth")
public class PaymentController {

    private final PaymentExecutionService paymentExecutionService;

    public PaymentController(PaymentExecutionService paymentExecutionService) {
        this.paymentExecutionService = paymentExecutionService;
    }

    @PostMapping("/invoices/{invoiceId}/pay")
    @Operation(summary = "Initiate idempotent payment (full or optional partial) for a FINALIZED invoice")
    public ResponseEntity<PaymentResponse> payInvoice(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID invoiceId,
            @Valid @RequestBody(required = false) InitiatePaymentRequest request,
            HttpServletRequest httpRequest
    ) {
        var result = paymentExecutionService.initiateInvoicePayment(
                organizationIdHeader,
                invoiceId,
                idempotencyKey,
                request,
                httpRequest.getRemoteAddr()
        );
        return ResponseEntity
                .status(result.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(result.payment());
    }

    @GetMapping
    @Operation(summary = "List payments and attempt histories scoped to the authorized organization")
    public ResponseEntity<PagedResponse<PaymentResponse>> listPayments(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID invoiceId,
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(paymentExecutionService.listPayments(
                organizationIdHeader, customerId, invoiceId, status, page, size));
    }

    @GetMapping("/{paymentId}")
    @Operation(summary = "Retrieve a single payment and its complete provider attempt history")
    public ResponseEntity<PaymentResponse> getPayment(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID paymentId
    ) {
        return ResponseEntity.ok(paymentExecutionService.getPayment(organizationIdHeader, paymentId));
    }

    @GetMapping("/invoices/{invoiceId}/summary")
    @Operation(summary = "Retrieve live payable balance, settlement status, payment attempts, and active dunning for an invoice")
    public ResponseEntity<InvoicePaymentOverviewResponse> getInvoicePaymentOverview(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID invoiceId
    ) {
        return ResponseEntity.ok(paymentExecutionService.getInvoicePaymentOverview(organizationIdHeader, invoiceId));
    }

    @PostMapping("/{paymentId}/resolve-review")
    @Operation(summary = "Resolve an uncertain/timed-out REQUIRES_REVIEW payment by an authorized billing administrator")
    public ResponseEntity<PaymentResponse> resolveReview(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID paymentId,
            @Valid @RequestBody ResolveReviewPaymentRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(paymentExecutionService.resolveReviewPayment(
                organizationIdHeader, paymentId, request, httpRequest.getRemoteAddr()));
    }
}
