package com.meterflow.catalogue.api;

import com.meterflow.catalogue.application.PricingCatalogueService;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * REST endpoints managing organization-scoped pricing plans, draft configurations,
 * validation checks, immutable publications, and version archival.
 */
@RestController
@Validated
@RequestMapping("/api/v1/pricing-plans")
@Tag(name = "Pricing Plans", description = "Configurable pricing plans and immutable version lifecycle")
@SecurityRequirement(name = "BearerAuth")
public class PricingPlanController {

    private final PricingCatalogueService catalogueService;

    public PricingPlanController(PricingCatalogueService catalogueService) {
        this.catalogueService = catalogueService;
    }

    @PostMapping
    @Operation(summary = "Create a logical pricing plan scoped to the authorized organization")
    public ResponseEntity<PricingPlanResponse> createPlan(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @Valid @RequestBody CreatePricingPlanRequest request,
            HttpServletRequest httpRequest
    ) {
        PricingPlanResponse created = catalogueService.createPlan(
                organizationIdHeader, request, httpRequest.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    @Operation(summary = "List pricing plans belonging to the authorized organization")
    public ResponseEntity<PagedResponse<PricingPlanResponse>> listPlans(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) CurrencyCode currency,
            @RequestParam(required = false) PricingPlanStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(catalogueService.listPlans(organizationIdHeader, currency, status, page, size));
    }

    @GetMapping("/{planId}")
    @Operation(summary = "Retrieve a pricing plan by identifier")
    public ResponseEntity<PricingPlanResponse> getPlan(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID planId
    ) {
        return ResponseEntity.ok(catalogueService.getPlan(organizationIdHeader, planId));
    }

    @PostMapping("/{planId}/versions")
    @Operation(summary = "Create a new DRAFT version with charge components, tiers, allowances, and commitments")
    public ResponseEntity<PricingPlanVersionResponse> createVersion(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID planId,
            @Valid @RequestBody UpsertPlanVersionRequest request,
            HttpServletRequest httpRequest
    ) {
        PricingPlanVersionResponse created = catalogueService.createDraftVersion(
                organizationIdHeader, planId, request, httpRequest.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/{planId}/versions")
    @Operation(summary = "List versions for a pricing plan")
    public ResponseEntity<PagedResponse<PricingPlanVersionSummaryResponse>> listVersions(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID planId,
            @RequestParam(required = false) PricingPlanVersionStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(catalogueService.listVersions(organizationIdHeader, planId, status, page, size));
    }

    @GetMapping("/{planId}/versions/{versionId}")
    @Operation(summary = "Retrieve a pricing plan version with all configured components and tiers")
    public ResponseEntity<PricingPlanVersionResponse> getVersion(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID planId,
            @PathVariable UUID versionId
    ) {
        return ResponseEntity.ok(catalogueService.getVersion(organizationIdHeader, planId, versionId));
    }

    @PutMapping("/{planId}/versions/{versionId}")
    @Operation(summary = "Update a DRAFT pricing plan version (rejected if PUBLISHED or ARCHIVED)")
    public ResponseEntity<PricingPlanVersionResponse> updateDraftVersion(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID planId,
            @PathVariable UUID versionId,
            @Valid @RequestBody UpsertPlanVersionRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(catalogueService.updateDraftVersion(
                organizationIdHeader, planId, versionId, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/{planId}/versions/{versionId}/validate")
    @Operation(summary = "Validate pricing components, tier continuity, currency alignment, and strategies")
    public ResponseEntity<PricingValidationResponse> validateVersion(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID planId,
            @PathVariable UUID versionId
    ) {
        return ResponseEntity.ok(catalogueService.validateVersion(organizationIdHeader, planId, versionId));
    }

    @PostMapping("/{planId}/versions/{versionId}/publish")
    @Operation(summary = "Publish a DRAFT pricing plan version and enforce immutability")
    public ResponseEntity<PricingPlanVersionResponse> publishVersion(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID planId,
            @PathVariable UUID versionId,
            @RequestBody(required = false) PublishPlanVersionRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(catalogueService.publishVersion(
                organizationIdHeader, planId, versionId, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/{planId}/versions/{versionId}/archive")
    @Operation(summary = "Archive a DRAFT or PUBLISHED pricing plan version")
    public ResponseEntity<PricingPlanVersionResponse> archiveVersion(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID planId,
            @PathVariable UUID versionId,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(catalogueService.archiveVersion(
                organizationIdHeader, planId, versionId, httpRequest.getRemoteAddr()));
    }
}
