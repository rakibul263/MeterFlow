package com.meterflow.webhook.api;

import com.meterflow.shared.api.PagedResponse;
import com.meterflow.webhook.application.WebhookEndpointService;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/v1/customer/webhook-endpoints")
@Tag(name = "Webhook Endpoints", description = "Tenant-scoped webhook endpoint registration, SSRF validation, and secret rotation")
@SecurityRequirement(name = "BearerAuth")
public class WebhookEndpointController {

    private final WebhookEndpointService endpointService;

    public WebhookEndpointController(WebhookEndpointService endpointService) {
        this.endpointService = endpointService;
    }

    @PostMapping
    @Operation(summary = "Register an encrypted HTTPS webhook endpoint and return signing secret once")
    public ResponseEntity<WebhookEndpointCreatedResponse> createEndpoint(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @Valid @RequestBody CreateWebhookEndpointRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(endpointService.createEndpoint(organizationIdHeader, request, httpRequest.getRemoteAddr()));
    }

    @GetMapping
    @Operation(summary = "List organization webhook endpoints without exposing secrets")
    public ResponseEntity<PagedResponse<WebhookEndpointResponse>> listEndpoints(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(endpointService.listEndpoints(
                organizationIdHeader, customerId, active, page, size));
    }

    @GetMapping("/{endpointId}")
    @Operation(summary = "Get a single webhook endpoint without exposing secrets")
    public ResponseEntity<WebhookEndpointResponse> getEndpoint(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID endpointId
    ) {
        return ResponseEntity.ok(endpointService.getEndpoint(organizationIdHeader, endpointId));
    }

    @PatchMapping("/{endpointId}")
    @Operation(summary = "Update webhook endpoint URL, event subscriptions, or activation status")
    public ResponseEntity<WebhookEndpointResponse> updateEndpoint(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID endpointId,
            @Valid @RequestBody UpdateWebhookEndpointRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(endpointService.updateEndpoint(
                organizationIdHeader, endpointId, request, httpRequest.getRemoteAddr()));
    }

    @DeleteMapping("/{endpointId}")
    @Operation(summary = "Deactivate a webhook endpoint while preserving historical delivery logs")
    public ResponseEntity<WebhookEndpointResponse> deactivateEndpoint(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID endpointId,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(endpointService.deactivateEndpoint(
                organizationIdHeader, endpointId, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/{endpointId}/rotate-secret")
    @Operation(summary = "Rotate HMAC signing secret with configurable grace period and one-time new secret return")
    public ResponseEntity<WebhookEndpointCreatedResponse> rotateSecret(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @PathVariable UUID endpointId,
            @Valid @RequestBody(required = false) RotateWebhookSecretRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(endpointService.rotateSecret(
                organizationIdHeader, endpointId, request, httpRequest.getRemoteAddr()));
    }
}
