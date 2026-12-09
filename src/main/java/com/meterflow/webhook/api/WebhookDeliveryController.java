package com.meterflow.webhook.api;

import com.meterflow.shared.api.PagedResponse;
import com.meterflow.webhook.application.WebhookDeliveryService;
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

import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/v1/customer/webhook-deliveries")
@Tag(name = "Webhook Deliveries", description = "Webhook delivery state, attempt history, backoff dispatching, and manual replay")
@SecurityRequirement(name = "BearerAuth")
public class WebhookDeliveryController {

    private final WebhookDeliveryService deliveryService;

    public WebhookDeliveryController(WebhookDeliveryService deliveryService) {
        this.deliveryService = deliveryService;
    }

    @GetMapping
    @Operation(summary = "List webhook deliveries scoped to the authorized organization")
    public ResponseEntity<PagedResponse<WebhookDeliveryResponse>> listDeliveries(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID endpointId,
            @RequestParam(required = false) WebhookDeliveryStatus status,
            @RequestParam(required = false) WebhookEventType eventType,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(deliveryService.listDeliveries(
                organizationIdHeader, endpointId, status, eventType, page, size));
    }

    @GetMapping("/{deliveryId}")
    @Operation(summary = "Retrieve complete webhook delivery details, immutable payload, attempts, and replay records")
    public ResponseEntity<WebhookDeliveryDetailResponse> getDelivery(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID deliveryId
    ) {
        return ResponseEntity.ok(deliveryService.getDeliveryDetail(organizationIdHeader, deliveryId));
    }

    @GetMapping("/{deliveryId}/attempts")
    @Operation(summary = "List paginated immutable HTTP delivery attempts")
    public ResponseEntity<PagedResponse<WebhookDeliveryAttemptResponse>> listAttempts(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID deliveryId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(deliveryService.listDeliveryAttempts(organizationIdHeader, deliveryId, page, size));
    }

    @PostMapping("/{deliveryId}/replay")
    @Operation(summary = "Manually replay a webhook delivery preserving original event ID and raw payload with an audit reason")
    public ResponseEntity<WebhookDeliveryDetailResponse> replayDelivery(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID deliveryId,
            @Valid @RequestBody ReplayWebhookDeliveryRequest request,
            HttpServletRequest httpRequest
    ) {
        var outcome = deliveryService.replayDelivery(
                organizationIdHeader, deliveryId, idempotencyKey, request, httpRequest.getRemoteAddr());
        return ResponseEntity.ok(outcome.detail());
    }

    @PostMapping("/dispatch-due")
    @Operation(summary = "Trigger bounded dispatch of due pending/retry-scheduled deliveries for the active organization")
    public ResponseEntity<WebhookDispatchBatchResultResponse> dispatchDue(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader
    ) {
        return ResponseEntity.ok(deliveryService.dispatchDueDeliveriesForTenant(organizationIdHeader));
    }
}
