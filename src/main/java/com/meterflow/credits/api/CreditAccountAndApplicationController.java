package com.meterflow.credits.api;

import com.meterflow.credits.application.CreditAccountAndGrantService;
import com.meterflow.credits.application.CreditApplicationService;
import com.meterflow.credits.application.CreditExpirationService;
import com.meterflow.credits.application.CreditReversalAndRefundService;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.domain.CurrencyCode;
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
@Tag(name = "Credits & Ledger", description = "Customer prepaid credit balances, grants, FEFO expiration, and invoice applications")
@SecurityRequirement(name = "BearerAuth")
public class CreditAccountAndApplicationController {

    private final CreditAccountAndGrantService accountAndGrantService;
    private final CreditApplicationService applicationService;
    private final CreditExpirationService expirationService;
    private final CreditReversalAndRefundService reversalService;

    public CreditAccountAndApplicationController(
            CreditAccountAndGrantService accountAndGrantService,
            CreditApplicationService applicationService,
            CreditExpirationService expirationService,
            CreditReversalAndRefundService reversalService
    ) {
        this.accountAndGrantService = accountAndGrantService;
        this.applicationService = applicationService;
        this.expirationService = expirationService;
        this.reversalService = reversalService;
    }

    @GetMapping("/customers/{customerId}/credits")
    @Operation(summary = "Retrieve customer credit account balances across currencies")
    public ResponseEntity<CustomerCreditsSummaryResponse> getCustomerCredits(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID customerId
    ) {
        return ResponseEntity.ok(accountAndGrantService.getCustomerCredits(organizationIdHeader, customerId));
    }

    @GetMapping("/customers/{customerId}/credits/ledger")
    @Operation(summary = "List immutable append-only credit ledger entries for a customer")
    public ResponseEntity<PagedResponse<CreditLedgerEntryResponse>> listCustomerLedger(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID customerId,
            @RequestParam(required = false) CurrencyCode currency,
            @RequestParam(required = false) CreditLedgerTransactionType transactionType,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(accountAndGrantService.listCustomerLedger(
                organizationIdHeader, customerId, currency, transactionType, page, size));
    }

    @GetMapping("/customers/{customerId}/credits/grants")
    @Operation(summary = "List credit grants and confirmed funding records for a customer")
    public ResponseEntity<PagedResponse<CreditGrantResponse>> listCustomerGrants(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID customerId,
            @RequestParam(required = false) CurrencyCode currency,
            @RequestParam(required = false) CreditGrantStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(accountAndGrantService.listCustomerGrants(
                organizationIdHeader, customerId, currency, status, page, size));
    }

    @PostMapping("/customers/{customerId}/credits/grants")
    @Operation(summary = "Issue an administrative credit grant or externally confirmed prepaid funding record")
    public ResponseEntity<CreditGrantResponse> createGrant(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID customerId,
            @RequestBody @Valid CreateCreditGrantRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(accountAndGrantService.grantOrFundCredit(
                organizationIdHeader, customerId, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/customers/{customerId}/credits/adjustments")
    @Operation(summary = "Apply an audited administrative credit balance adjustment")
    public ResponseEntity<CreditAccountResponse> adjustBalance(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID customerId,
            @RequestBody @Valid AdjustCreditBalanceRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(accountAndGrantService.adjustBalance(
                organizationIdHeader, customerId, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/customers/{customerId}/credits/status")
    @Operation(summary = "Transition credit account lifecycle state (ACTIVE, FROZEN, CLOSED)")
    public ResponseEntity<CreditAccountResponse> transitionAccountStatus(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID customerId,
            @RequestBody @Valid TransitionCreditAccountStatusRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(accountAndGrantService.transitionAccountStatus(
                organizationIdHeader, customerId, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/customers/{customerId}/credits/reconcile")
    @Operation(summary = "Reconcile account balance projection directly against append-only ledger history")
    public ResponseEntity<ReconcileCreditAccountResponse> reconcileAccount(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID customerId,
            @RequestParam CurrencyCode currency
    ) {
        return ResponseEntity.ok(accountAndGrantService.reconcileAccount(organizationIdHeader, customerId, currency));
    }

    @GetMapping("/credit-grants/{grantId}")
    @Operation(summary = "Retrieve a single credit grant by ID")
    public ResponseEntity<CreditGrantResponse> getGrant(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID grantId
    ) {
        return ResponseEntity.ok(accountAndGrantService.getGrant(organizationIdHeader, grantId));
    }

    @PostMapping("/credit-grants/{grantId}/reverse")
    @Operation(summary = "Compensating reversal of remaining unused credit grant balance")
    public ResponseEntity<CreditReversalResponse> reverseGrant(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID grantId,
            @RequestBody @Valid ReverseCreditOperationRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(reversalService.reverseGrant(
                organizationIdHeader, grantId, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/credits/expirations/run")
    @Operation(summary = "Execute bounded batch expiration of due expiring credit grants")
    public ResponseEntity<CreditExpirationBatchResult> runExpirations(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader
    ) {
        return ResponseEntity.ok(expirationService.triggerManualExpirationPass(organizationIdHeader));
    }

    @PostMapping("/invoices/{invoiceId}/credits/apply")
    @Operation(summary = "Atomically apply available FEFO credit balance to a FINALIZED invoice")
    public ResponseEntity<CreditApplicationResponse> applyCreditToInvoice(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID invoiceId,
            @RequestBody(required = false) @Valid ApplyCreditToInvoiceRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(applicationService.applyCreditToInvoice(
                organizationIdHeader, invoiceId, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }

    @GetMapping("/invoices/{invoiceId}/credits")
    @Operation(summary = "Retrieve credit summary, applied credits, and credit notes for an invoice")
    public ResponseEntity<InvoiceCreditsResponse> getInvoiceCredits(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID invoiceId
    ) {
        return ResponseEntity.ok(applicationService.getInvoiceCredits(organizationIdHeader, invoiceId));
    }

    @PostMapping("/credit-applications/{applicationId}/reverse")
    @Operation(summary = "Compensating reversal of a credit application back into customer grants and invoice payable")
    public ResponseEntity<CreditReversalResponse> reverseApplication(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID applicationId,
            @RequestBody @Valid ReverseCreditOperationRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(reversalService.reverseApplication(
                organizationIdHeader, applicationId, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }
}
