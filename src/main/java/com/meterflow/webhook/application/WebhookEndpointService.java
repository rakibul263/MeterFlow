package com.meterflow.webhook.application;

import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.webhook.api.CreateWebhookEndpointRequest;
import com.meterflow.webhook.api.RotateWebhookSecretRequest;
import com.meterflow.webhook.api.UpdateWebhookEndpointRequest;
import com.meterflow.webhook.api.WebhookDeliveryStatus;
import com.meterflow.webhook.api.WebhookEndpointCreatedResponse;
import com.meterflow.webhook.api.WebhookEndpointResponse;
import com.meterflow.webhook.api.WebhookEventType;
import com.meterflow.webhook.api.WebhookSecretStatus;
import com.meterflow.webhook.domain.WebhookDnsResolver;
import com.meterflow.webhook.domain.WebhookErrorCode;
import com.meterflow.webhook.domain.WebhookException;
import com.meterflow.webhook.domain.WebhookSecretGenerator;
import com.meterflow.webhook.domain.WebhookUrlValidator;
import com.meterflow.webhook.infrastructure.AesGcmSecretEncryptor;
import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointEventSubscriptionEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointEventSubscriptionJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointSecretEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointSecretJpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Manages tenant-scoped webhook endpoints, event subscriptions, SSRF/HTTPS URL enforcement,
 * AES-256-GCM signing secret encryption, rotation, and safe deactivation.
 */
@Service
public class WebhookEndpointService {

    private final WebhookOrganizationContextResolver contextResolver;
    private final WebhookEndpointJpaRepository endpointRepository;
    private final WebhookEndpointEventSubscriptionJpaRepository subscriptionRepository;
    private final WebhookEndpointSecretJpaRepository secretRepository;
    private final WebhookDeliveryJpaRepository deliveryRepository;
    private final WebhookUrlValidator urlValidator;
    private final WebhookDnsResolver dnsResolver;
    private final AesGcmSecretEncryptor encryptor;
    private final AuditRecorder auditRecorder;
    private final ClockProvider clockProvider;
    private final MeterFlowWebhookProperties properties;

    public WebhookEndpointService(
            WebhookOrganizationContextResolver contextResolver,
            WebhookEndpointJpaRepository endpointRepository,
            WebhookEndpointEventSubscriptionJpaRepository subscriptionRepository,
            WebhookEndpointSecretJpaRepository secretRepository,
            WebhookDeliveryJpaRepository deliveryRepository,
            WebhookUrlValidator urlValidator,
            WebhookDnsResolver dnsResolver,
            AesGcmSecretEncryptor encryptor,
            AuditRecorder auditRecorder,
            ClockProvider clockProvider,
            MeterFlowWebhookProperties properties
    ) {
        this.contextResolver = contextResolver;
        this.endpointRepository = endpointRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.secretRepository = secretRepository;
        this.deliveryRepository = deliveryRepository;
        this.urlValidator = urlValidator;
        this.dnsResolver = dnsResolver;
        this.encryptor = encryptor;
        this.auditRecorder = auditRecorder;
        this.clockProvider = clockProvider;
        this.properties = properties;
    }

    @Transactional
    public WebhookEndpointCreatedResponse createEndpoint(
            String orgHeader,
            CreateWebhookEndpointRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.API_INTEGRATION_MANAGE);
        validateUrl(request.url());
        if (request.subscribedEvents() == null || request.subscribedEvents().isEmpty()) {
            throw new WebhookException(
                    WebhookErrorCode.INVALID_EVENT_SUBSCRIPTION,
                    "At least one supported webhook event type is required."
            );
        }

        Instant now = clockProvider.now();
        UUID endpointId = UuidV7Generator.next();
        boolean active = request.active() == null || request.active();

        WebhookEndpointEntity endpoint = new WebhookEndpointEntity(
                endpointId,
                tenant.organizationId(),
                request.customerId(),
                request.url().trim(),
                request.description() != null && !request.description().isBlank() ? request.description().trim() : null,
                active,
                now
        );
        endpointRepository.saveAndFlush(endpoint);

        List<WebhookEndpointEventSubscriptionEntity> subs = replaceSubscriptions(
                endpointId, tenant.organizationId(), request.subscribedEvents(), now);

        String rawSecret = WebhookSecretGenerator.generateSecret();
        WebhookEndpointSecretEntity secret = new WebhookEndpointSecretEntity(
                UuidV7Generator.next(),
                endpointId,
                tenant.organizationId(),
                1,
                WebhookSecretGenerator.extractPrefix(rawSecret),
                encryptor.encrypt(rawSecret),
                now
        );
        secretRepository.saveAndFlush(secret);

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "WEBHOOK_ENDPOINT_CREATED", "WEBHOOK_ENDPOINT", endpointId,
                Map.of("url", endpoint.getUrl(), "eventsCount", subs.size()), clientIp
        ));

        return new WebhookEndpointCreatedResponse(
                WebhookMapper.toEndpointResponse(endpoint, subs, secret),
                rawSecret,
                secret.getSecretVersion(),
                "Store this signing secret securely; it will not be shown again."
        );
    }

    @Transactional(readOnly = true)
    public PagedResponse<WebhookEndpointResponse> listEndpoints(
            String orgHeader,
            UUID customerId,
            Boolean active,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<WebhookEndpointEntity> rows = endpointRepository.searchEndpoints(
                tenant.organizationId(), customerId, active, pageable);
        return PagedResponse.from(rows.map(this::toDetailedEndpointResponse));
    }

    @Transactional(readOnly = true)
    public WebhookEndpointResponse getEndpoint(String orgHeader, UUID endpointId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        WebhookEndpointEntity entity = endpointRepository.findByIdAndOrganizationId(endpointId, tenant.organizationId())
                .orElseThrow(() -> new WebhookException(
                        WebhookErrorCode.ENDPOINT_NOT_FOUND, "Webhook endpoint " + endpointId + " was not found."));
        return toDetailedEndpointResponse(entity);
    }

    @Transactional
    public WebhookEndpointResponse updateEndpoint(
            String orgHeader,
            UUID endpointId,
            UpdateWebhookEndpointRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.API_INTEGRATION_MANAGE);
        WebhookEndpointEntity endpoint = endpointRepository
                .findForUpdateByIdAndOrganizationId(endpointId, tenant.organizationId())
                .orElseThrow(() -> new WebhookException(
                        WebhookErrorCode.ENDPOINT_NOT_FOUND, "Webhook endpoint " + endpointId + " was not found."));

        if (request.url() != null) {
            validateUrl(request.url());
        }
        if (request.subscribedEvents() != null && request.subscribedEvents().isEmpty()) {
            throw new WebhookException(
                    WebhookErrorCode.INVALID_EVENT_SUBSCRIPTION,
                    "Subscribed event set cannot be emptied; deactivate the endpoint instead."
            );
        }

        Instant now = clockProvider.now();
        boolean wasActive = endpoint.isActive();
        endpoint.updateConfiguration(
                request.url() != null ? request.url().trim() : null,
                request.description(),
                request.active(),
                now
        );
        endpointRepository.saveAndFlush(endpoint);

        List<WebhookEndpointEventSubscriptionEntity> subs = request.subscribedEvents() != null
                ? replaceSubscriptions(endpointId, tenant.organizationId(), request.subscribedEvents(), now)
                : subscriptionRepository.findByWebhookEndpointIdOrderByEventTypeAsc(endpointId);

        if (wasActive && !endpoint.isActive()) {
            cancelPendingDeliveriesForEndpoint(tenant.organizationId(), endpointId, "Endpoint deactivated", now);
        }

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "WEBHOOK_ENDPOINT_UPDATED", "WEBHOOK_ENDPOINT", endpointId,
                Map.of("active", endpoint.isActive()), clientIp
        ));

        WebhookEndpointSecretEntity activeSecret = secretRepository
                .findByWebhookEndpointIdAndStatus(endpointId, WebhookSecretStatus.ACTIVE)
                .orElse(null);
        return WebhookMapper.toEndpointResponse(endpoint, subs, activeSecret);
    }

    @Transactional
    public WebhookEndpointResponse deactivateEndpoint(
            String orgHeader,
            UUID endpointId,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.API_INTEGRATION_MANAGE);
        WebhookEndpointEntity endpoint = endpointRepository
                .findForUpdateByIdAndOrganizationId(endpointId, tenant.organizationId())
                .orElseThrow(() -> new WebhookException(
                        WebhookErrorCode.ENDPOINT_NOT_FOUND, "Webhook endpoint " + endpointId + " was not found."));

        Instant now = clockProvider.now();
        endpoint.deactivate(now);
        endpointRepository.saveAndFlush(endpoint);
        cancelPendingDeliveriesForEndpoint(tenant.organizationId(), endpointId, "Endpoint deactivated via DELETE", now);

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "WEBHOOK_ENDPOINT_DEACTIVATED", "WEBHOOK_ENDPOINT", endpointId,
                Map.of(), clientIp
        ));

        return toDetailedEndpointResponse(endpoint);
    }

    @Transactional
    public WebhookEndpointCreatedResponse rotateSecret(
            String orgHeader,
            UUID endpointId,
            RotateWebhookSecretRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.API_INTEGRATION_MANAGE);
        WebhookEndpointEntity endpoint = endpointRepository
                .findForUpdateByIdAndOrganizationId(endpointId, tenant.organizationId())
                .orElseThrow(() -> new WebhookException(
                        WebhookErrorCode.ENDPOINT_NOT_FOUND, "Webhook endpoint " + endpointId + " was not found."));

        Instant now = clockProvider.now();
        boolean revokeNow = request != null && Boolean.TRUE.equals(request.revokePreviousImmediately());
        Duration gracePeriod = (request != null && request.graceHours() != null)
                ? Duration.ofHours(request.graceHours())
                : (properties.secretGracePeriod() != null ? properties.secretGracePeriod() : Duration.ofDays(1));
        Instant graceExpiresAt = now.plus(gracePeriod);

        WebhookEndpointSecretEntity previous = secretRepository.findActiveForUpdate(endpointId).orElse(null);
        int nextVersion = secretRepository.findFirstByWebhookEndpointIdOrderBySecretVersionDesc(endpointId)
                .map(s -> s.getSecretVersion() + 1)
                .orElse(1);

        if (previous != null) {
            if (revokeNow || gracePeriod.isZero()) {
                previous.revoke(now);
            } else {
                previous.moveToGrace(graceExpiresAt);
            }
            secretRepository.saveAndFlush(previous);
        }

        String rawSecret = WebhookSecretGenerator.generateSecret();
        WebhookEndpointSecretEntity nextSecret = new WebhookEndpointSecretEntity(
                UuidV7Generator.next(),
                endpointId,
                tenant.organizationId(),
                nextVersion,
                WebhookSecretGenerator.extractPrefix(rawSecret),
                encryptor.encrypt(rawSecret),
                now
        );
        secretRepository.saveAndFlush(nextSecret);

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "WEBHOOK_SECRET_ROTATED", "WEBHOOK_ENDPOINT", endpointId,
                Map.of("newVersion", nextVersion, "revokedPreviousImmediately", revokeNow), clientIp
        ));

        List<WebhookEndpointEventSubscriptionEntity> subs =
                subscriptionRepository.findByWebhookEndpointIdOrderByEventTypeAsc(endpointId);
        return new WebhookEndpointCreatedResponse(
                WebhookMapper.toEndpointResponse(endpoint, subs, nextSecret),
                rawSecret,
                nextVersion,
                revokeNow
                        ? "Previous signing secret was immediately revoked."
                        : "Previous signing secret moved to GRACE period until " + graceExpiresAt + "."
        );
    }

    public WebhookEndpointResponse toDetailedEndpointResponse(WebhookEndpointEntity endpoint) {
        List<WebhookEndpointEventSubscriptionEntity> subs =
                subscriptionRepository.findByWebhookEndpointIdOrderByEventTypeAsc(endpoint.getId());
        WebhookEndpointSecretEntity activeSecret = secretRepository
                .findByWebhookEndpointIdAndStatus(endpoint.getId(), WebhookSecretStatus.ACTIVE)
                .orElse(null);
        return WebhookMapper.toEndpointResponse(endpoint, subs, activeSecret);
    }

    private void validateUrl(String url) {
        var sec = properties.security();
        urlValidator.validate(url, sec.requireHttps(), sec.allowPrivateTargets(), dnsResolver);
    }

    private List<WebhookEndpointEventSubscriptionEntity> replaceSubscriptions(
            UUID endpointId,
            UUID organizationId,
            Set<WebhookEventType> eventTypes,
            Instant now
    ) {
        subscriptionRepository.deleteByWebhookEndpointId(endpointId);
        subscriptionRepository.flush();
        List<WebhookEndpointEventSubscriptionEntity> created = eventTypes.stream()
                .distinct()
                .map(type -> new WebhookEndpointEventSubscriptionEntity(
                        UuidV7Generator.next(), endpointId, organizationId, type, now))
                .toList();
        return subscriptionRepository.saveAllAndFlush(created);
    }

    private void cancelPendingDeliveriesForEndpoint(
            UUID organizationId,
            UUID endpointId,
            String reason,
            Instant now
    ) {
        var pendingPage = deliveryRepository.searchDeliveries(
                organizationId, endpointId, WebhookDeliveryStatus.PENDING, null, PageRequest.of(0, 500));
        for (WebhookDeliveryEntity d : pendingPage.getContent()) {
            d.markCancelled(reason, now);
            deliveryRepository.saveAndFlush(d);
        }
        var scheduledPage = deliveryRepository.searchDeliveries(
                organizationId, endpointId, WebhookDeliveryStatus.RETRY_SCHEDULED, null, PageRequest.of(0, 500));
        for (WebhookDeliveryEntity d : scheduledPage.getContent()) {
            d.markCancelled(reason, now);
            deliveryRepository.saveAndFlush(d);
        }
    }
}
