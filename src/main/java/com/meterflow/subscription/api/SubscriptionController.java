package com.meterflow.subscription.api;

import com.meterflow.shared.api.PagedResponse;
import com.meterflow.subscription.application.SubscriptionManagementService;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Tenant-safe REST API managing customer subscription lifecycles, trials,
 * immediate/scheduled plan changes, proration history, pause/resume, and cancellations.
 */
@RestController
@Validated
@RequestMapping("/api/v1/subscriptions")
@Tag(name = "Subscriptions", description = "Subscription lifecycle, trials, plan changes, proration, and history")
@SecurityRequirement(name = "BearerAuth")
public class SubscriptionController {

    private final SubscriptionManagementService subscriptionService;

    public SubscriptionController(SubscriptionManagementService subscriptionService) {
        this.subscriptionService = subscriptionService;
    }

    @PostMapping
    @Operation(summary = "Provision a customer subscription pinned to an immutable PUBLISHED plan version")
    public ResponseEntity<SubscriptionResponse> createSubscription(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateSubscriptionRequest request,
            HttpServletRequest httpRequest
    ) {
        SubscriptionResponse created = subscriptionService.createSubscription(
                organizationIdHeader, idempotencyKey, request, httpRequest.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/trial-configurations")
    @Operation(summary = "Register or update default trial policy for a pricing plan version")
    public ResponseEntity<TrialConfigurationResponse> upsertTrialConfiguration(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @Valid @RequestBody CreateTrialConfigurationRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(subscriptionService.upsertTrialConfiguration(
                organizationIdHeader, request, httpRequest.getRemoteAddr()));
    }

    @GetMapping
    @Operation(summary = "List subscriptions scoped to the authorized organization")
    public ResponseEntity<PagedResponse<SubscriptionResponse>> listSubscriptions(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) SubscriptionStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(subscriptionService.listSubscriptions(
                organizationIdHeader, customerId, status, page, size));
    }

    @GetMapping("/{subscriptionId}")
    @Operation(summary = "Retrieve a single subscription")
    public ResponseEntity<SubscriptionResponse> getSubscription(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID subscriptionId
    ) {
        return ResponseEntity.ok(subscriptionService.getSubscription(organizationIdHeader, subscriptionId));
    }

    @GetMapping("/{subscriptionId}/periods")
    @Operation(summary = "List billing periods associated with a subscription")
    public ResponseEntity<List<SubscriptionPeriodResponse>> listPeriods(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID subscriptionId
    ) {
        return ResponseEntity.ok(subscriptionService.listPeriods(organizationIdHeader, subscriptionId));
    }

    @GetMapping("/{subscriptionId}/history")
    @Operation(summary = "Retrieve immutable audit history of subscription transitions and changes")
    public ResponseEntity<PagedResponse<SubscriptionHistoryResponse>> getHistory(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID subscriptionId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(subscriptionService.getHistory(
                organizationIdHeader, subscriptionId, page, size));
    }

    @GetMapping("/{subscriptionId}/prorations")
    @Operation(summary = "List proration calculation adjustments and mathematical traces for a subscription")
    public ResponseEntity<PagedResponse<ProrationAdjustmentResponse>> listProrations(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID subscriptionId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(subscriptionService.listProrationAdjustments(
                organizationIdHeader, subscriptionId, page, size));
    }

    @PostMapping("/{subscriptionId}/activate")
    @Operation(summary = "Activate a PENDING subscription into ACTIVE")
    public ResponseEntity<SubscriptionResponse> activate(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID subscriptionId,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(subscriptionService.activatePending(
                organizationIdHeader, subscriptionId, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/{subscriptionId}/start-trial")
    @Operation(summary = "Start a trial on a PENDING subscription")
    public ResponseEntity<SubscriptionResponse> startTrial(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID subscriptionId,
            @RequestBody(required = false) @Valid TrialConfigRequest trialConfig,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(subscriptionService.startTrialOnPending(
                organizationIdHeader, subscriptionId, trialConfig, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/{subscriptionId}/changes")
    @Operation(summary = "Apply immediate upgrade/downgrade with proration or schedule end-of-period change")
    public ResponseEntity<SubscriptionChangeResponse> requestPlanChange(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID subscriptionId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody SubscriptionChangeRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(subscriptionService.requestPlanChange(
                organizationIdHeader, subscriptionId, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }

    @GetMapping("/{subscriptionId}/changes")
    @Operation(summary = "List plan and seat changes requested for a subscription")
    public ResponseEntity<PagedResponse<SubscriptionChangeResponse>> listChanges(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID subscriptionId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(subscriptionService.listChanges(
                organizationIdHeader, subscriptionId, page, size));
    }

    @DeleteMapping("/{subscriptionId}/changes/{changeId}")
    @Operation(summary = "Cancel a scheduled PENDING end-of-period subscription change")
    public ResponseEntity<SubscriptionChangeResponse> cancelScheduledChange(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID subscriptionId,
            @PathVariable UUID changeId,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(subscriptionService.cancelScheduledChange(
                organizationIdHeader, subscriptionId, changeId, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/{subscriptionId}/pause")
    @Operation(summary = "Pause an ACTIVE subscription immediately (preserving cycle anchor)")
    public ResponseEntity<SubscriptionResponse> pause(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID subscriptionId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) @Valid PauseSubscriptionRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(subscriptionService.pauseSubscription(
                organizationIdHeader, subscriptionId, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/{subscriptionId}/resume")
    @Operation(summary = "Resume a PAUSED subscription back to ACTIVE")
    public ResponseEntity<SubscriptionResponse> resume(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID subscriptionId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(subscriptionService.resumeSubscription(
                organizationIdHeader, subscriptionId, idempotencyKey, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/{subscriptionId}/cancel")
    @Operation(summary = "Cancel a subscription immediately or schedule cancellation at period end")
    public ResponseEntity<SubscriptionResponse> cancel(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID subscriptionId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CancelSubscriptionRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(subscriptionService.cancelSubscription(
                organizationIdHeader, subscriptionId, idempotencyKey, request, httpRequest.getRemoteAddr()));
    }
}
