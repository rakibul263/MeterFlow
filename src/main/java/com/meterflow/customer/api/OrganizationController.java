package com.meterflow.customer.api;

import com.meterflow.customer.application.OrganizationMembershipService;
import com.meterflow.customer.application.OrganizationService;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Multi-tenant customer organization and membership management endpoints.
 */
@RestController
@Validated
@RequestMapping("/api/v1/organizations")
@Tag(name = "Organizations", description = "Customer organization and membership management")
@SecurityRequirement(name = "BearerAuth")
public class OrganizationController {

    private final OrganizationService organizationService;
    private final OrganizationMembershipService membershipService;
    private final CurrentActorAccessor currentActorAccessor;

    public OrganizationController(
            OrganizationService organizationService,
            OrganizationMembershipService membershipService,
            CurrentActorAccessor currentActorAccessor
    ) {
        this.organizationService = organizationService;
        this.membershipService = membershipService;
        this.currentActorAccessor = currentActorAccessor;
    }

    @PostMapping
    @Operation(summary = "Create a new customer organization with current user as OWNER")
    public ResponseEntity<OrganizationSummary> createOrganization(
            @Valid @RequestBody CreateOrganizationRequest request,
            HttpServletRequest httpRequest
    ) {
        AuthenticatedActor actor = currentActorAccessor.getRequiredActor();
        OrganizationSummary created = organizationService.createOrganizationForUser(
                actor.userId(),
                actor.email(),
                actor.platformRole().name(),
                request,
                httpRequest.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    @Operation(summary = "List organizations accessible to the current user")
    public ResponseEntity<PagedResponse<OrganizationSummary>> listMyOrganizations(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(organizationService.listMyOrganizations(page, size));
    }

    @GetMapping("/{organizationId}")
    @Operation(summary = "Get details of an organization the user belongs to")
    public ResponseEntity<OrganizationSummary> getOrganization(@PathVariable UUID organizationId) {
        return ResponseEntity.ok(organizationService.getOrganization(organizationId));
    }

    @PatchMapping("/{organizationId}")
    @Operation(summary = "Update permitted organization profile fields")
    public ResponseEntity<OrganizationSummary> updateOrganization(
            @PathVariable UUID organizationId,
            @Valid @RequestBody UpdateOrganizationRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(organizationService.updateOrganization(
                organizationId,
                request,
                httpRequest.getRemoteAddr()
        ));
    }

    @PostMapping("/{organizationId}/members")
    @Operation(summary = "Add an existing user to the organization")
    public ResponseEntity<OrganizationMemberResponse> addMember(
            @PathVariable UUID organizationId,
            @Valid @RequestBody AddMemberRequest request,
            HttpServletRequest httpRequest
    ) {
        OrganizationMemberResponse added = membershipService.addMember(
                organizationId,
                request,
                httpRequest.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(added);
    }

    @GetMapping("/{organizationId}/members")
    @Operation(summary = "List active members of an organization")
    public ResponseEntity<PagedResponse<OrganizationMemberResponse>> listMembers(
            @PathVariable UUID organizationId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(membershipService.listMembers(organizationId, page, size));
    }

    @GetMapping("/{organizationId}/members/{memberId}")
    @Operation(summary = "Get a specific member of an organization")
    public ResponseEntity<OrganizationMemberResponse> getMember(
            @PathVariable UUID organizationId,
            @PathVariable UUID memberId
    ) {
        return ResponseEntity.ok(membershipService.getMember(organizationId, memberId));
    }

    @PatchMapping("/{organizationId}/members/{memberId}/role")
    @Operation(summary = "Change an organization member's role")
    public ResponseEntity<OrganizationMemberResponse> changeMemberRole(
            @PathVariable UUID organizationId,
            @PathVariable UUID memberId,
            @Valid @RequestBody ChangeMemberRoleRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(membershipService.changeMemberRole(
                organizationId,
                memberId,
                request,
                httpRequest.getRemoteAddr()
        ));
    }

    @DeleteMapping("/{organizationId}/members/{memberId}")
    @Operation(summary = "Remove a member from an organization")
    public ResponseEntity<Void> removeMember(
            @PathVariable UUID organizationId,
            @PathVariable UUID memberId,
            HttpServletRequest httpRequest
    ) {
        membershipService.removeMember(organizationId, memberId, httpRequest.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }
}
