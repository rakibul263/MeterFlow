package com.meterflow.customer.api;

import com.meterflow.customer.application.OrganizationService;
import com.meterflow.shared.api.PagedResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Platform administrator endpoints strictly isolated from customer organization memberships.
 */
@RestController
@Validated
@RequestMapping("/api/v1/platform/organizations")
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
@Tag(name = "Platform Administration", description = "Internal platform administrator governance endpoints")
@SecurityRequirement(name = "BearerAuth")
public class PlatformOrganizationController {

    private final OrganizationService organizationService;

    public PlatformOrganizationController(OrganizationService organizationService) {
        this.organizationService = organizationService;
    }

    @GetMapping
    @Operation(summary = "List all organizations across the platform (PLATFORM_ADMIN only)")
    public ResponseEntity<PagedResponse<OrganizationSummary>> listAllOrganizations(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(organizationService.listAllOrganizationsForPlatformAdmin(page, size));
    }

    @PatchMapping("/{organizationId}/status")
    @Operation(summary = "Update an organization's lifecycle status (PLATFORM_ADMIN only)")
    public ResponseEntity<OrganizationSummary> updateStatus(
            @PathVariable UUID organizationId,
            @Valid @RequestBody UpdateOrganizationStatusRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(organizationService.updateOrganizationStatusByPlatformAdmin(
                organizationId,
                request.status(),
                httpRequest.getRemoteAddr()
        ));
    }
}
