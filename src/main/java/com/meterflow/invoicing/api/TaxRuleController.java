package com.meterflow.invoicing.api;

import com.meterflow.invoicing.application.TaxRuleService;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Tenant-safe REST API managing effective-dated organization tax and VAT rules.
 */
@RestController
@Validated
@RequestMapping("/api/v1/tax-rules")
@Tag(name = "Tax Rules", description = "Configurable effective-dated organization tax and VAT rules")
@SecurityRequirement(name = "BearerAuth")
public class TaxRuleController {

    private final TaxRuleService taxRuleService;

    public TaxRuleController(TaxRuleService taxRuleService) {
        this.taxRuleService = taxRuleService;
    }

    @PostMapping
    @Operation(summary = "Create an effective-dated tax or VAT rule")
    public ResponseEntity<TaxRuleResponse> createTaxRule(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @Valid @RequestBody CreateTaxRuleRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                taxRuleService.createTaxRule(organizationIdHeader, request, httpRequest.getRemoteAddr()));
    }

    @PutMapping("/{taxRuleId}")
    @Operation(summary = "Update a tax rule (preserves finalized invoice historical snapshots)")
    public ResponseEntity<TaxRuleResponse> updateTaxRule(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID taxRuleId,
            @Valid @RequestBody UpdateTaxRuleRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(
                taxRuleService.updateTaxRule(organizationIdHeader, taxRuleId, request, httpRequest.getRemoteAddr()));
    }

    @GetMapping
    @Operation(summary = "List tax rules scoped to the authorized organization")
    public ResponseEntity<PagedResponse<TaxRuleResponse>> listTaxRules(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(taxRuleService.listTaxRules(organizationIdHeader, active, page, size));
    }

    @GetMapping("/{taxRuleId}")
    @Operation(summary = "Get a single tax rule")
    public ResponseEntity<TaxRuleResponse> getTaxRule(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID taxRuleId
    ) {
        return ResponseEntity.ok(taxRuleService.getTaxRule(organizationIdHeader, taxRuleId));
    }
}
