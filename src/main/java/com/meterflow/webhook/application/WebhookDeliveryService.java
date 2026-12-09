package com.meterflow.webhook.application;

import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.webhook.api.ReplayWebhookDeliveryRequest;
import com.meterflow.webhook.api.WebhookDeliveryAttemptResponse;
import com.meterflow.webhook.api.WebhookDeliveryDetailResponse;
import com.meterflow.webhook.api.WebhookDeliveryResponse;
import com.meterflow.webhook.api.WebhookDeliveryStatus;
import com.meterflow.webhook.api.WebhookDispatchBatchResultResponse;
import com.meterflow.webhook.api.WebhookEndpointResponse;
import com.meterflow.webhook.api.WebhookEventType;
import com.meterflow.webhook.api.WebhookQueryApi;
import com.meterflow.webhook.domain.WebhookErrorCode;
import com.meterflow.webhook.domain.WebhookException;
import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryAttemptJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookEventEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEventJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookReplayRecordJpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class WebhookDeliveryService implements WebhookQueryApi {

    private final WebhookOrganizationContextResolver contextResolver;
    private final WebhookEndpointService endpointService;
    private final WebhookEndpointJpaRepository endpointRepository;
    private final WebhookEventJpaRepository eventRepository;
    private final WebhookDeliveryJpaRepository deliveryRepository;
    private final WebhookDeliveryAttemptJpaRepository attemptRepository;
    private final WebhookReplayRecordJpaRepository replayRepository;
    private final WebhookDeliveryTransactionHelper txHelper;
    private final SingleWebhookDeliveryExecutor singleExecutor;
    private final ClockProvider clockProvider;
    private final MeterFlowWebhookProperties properties;

    public WebhookDeliveryService(
            WebhookOrganizationContextResolver contextResolver,
            WebhookEndpointService endpointService,
            WebhookEndpointJpaRepository endpointRepository,
            WebhookEventJpaRepository eventRepository,
            WebhookDeliveryJpaRepository deliveryRepository,
            WebhookDeliveryAttemptJpaRepository attemptRepository,
            WebhookReplayRecordJpaRepository replayRepository,
            WebhookDeliveryTransactionHelper txHelper,
            SingleWebhookDeliveryExecutor singleExecutor,
            ClockProvider clockProvider,
            MeterFlowWebhookProperties properties
    ) {
        this.contextResolver = contextResolver;
        this.endpointService = endpointService;
        this.endpointRepository = endpointRepository;
        this.eventRepository = eventRepository;
        this.deliveryRepository = deliveryRepository;
        this.attemptRepository = attemptRepository;
        this.replayRepository = replayRepository;
        this.txHelper = txHelper;
        this.singleExecutor = singleExecutor;
        this.clockProvider = clockProvider;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public PagedResponse<WebhookDeliveryResponse> listDeliveries(
            String orgHeader,
            UUID endpointId,
            WebhookDeliveryStatus status,
            WebhookEventType eventType,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<WebhookDeliveryEntity> rows = deliveryRepository.searchDeliveries(
                tenant.organizationId(), endpointId, status, eventType, pageable);
        return PagedResponse.from(rows.map(WebhookMapper::toDeliveryResponse));
    }

    @Transactional(readOnly = true)
    public WebhookDeliveryDetailResponse getDeliveryDetail(String orgHeader, UUID deliveryId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        WebhookDeliveryEntity delivery = deliveryRepository
                .findByIdAndOrganizationId(deliveryId, tenant.organizationId())
                .orElseThrow(() -> new WebhookException(
                        WebhookErrorCode.DELIVERY_NOT_FOUND, "Webhook delivery " + deliveryId + " was not found."));
        WebhookEventEntity event = eventRepository.findById(delivery.getWebhookEventId()).orElseThrow();
        String endpointUrl = endpointRepository.findById(delivery.getWebhookEndpointId())
                .map(WebhookEndpointEntity::getUrl)
                .orElse(null);

        var attempts = attemptRepository.findByWebhookDeliveryIdOrderByAttemptNumberAsc(deliveryId)
                .stream()
                .map(WebhookMapper::toAttemptResponse)
                .toList();
        var replays = replayRepository.findByWebhookDeliveryIdOrderByRequestedAtDesc(deliveryId)
                .stream()
                .map(WebhookMapper::toReplayResponse)
                .toList();

        return new WebhookDeliveryDetailResponse(
                WebhookMapper.toDeliveryResponse(delivery),
                endpointUrl,
                event.getApiVersion(),
                event.getRawPayload(),
                attempts,
                replays
        );
    }

    @Transactional(readOnly = true)
    public PagedResponse<WebhookDeliveryAttemptResponse> listDeliveryAttempts(
            String orgHeader,
            UUID deliveryId,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        deliveryRepository.findByIdAndOrganizationId(deliveryId, tenant.organizationId())
                .orElseThrow(() -> new WebhookException(
                        WebhookErrorCode.DELIVERY_NOT_FOUND, "Webhook delivery " + deliveryId + " was not found."));
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        return PagedResponse.from(attemptRepository
                .findByWebhookDeliveryIdAndOrganizationIdOrderByAttemptNumberDesc(
                        deliveryId, tenant.organizationId(), pageable)
                .map(WebhookMapper::toAttemptResponse));
    }

    public ReplayOutcome replayDelivery(
            String orgHeader,
            UUID deliveryId,
            String idempotencyKey,
            ReplayWebhookDeliveryRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.API_INTEGRATION_MANAGE);
        var claim = txHelper.claimForManualReplay(
                tenant.organizationId(),
                deliveryId,
                idempotencyKey,
                request.reason(),
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.actorEmail(),
                clientIp
        );
        if (!claim.idempotentReplay() && claim.claimed() && claim.plan() != null) {
            singleExecutor.executeManualReplayPlan(claim.plan());
        }
        WebhookDeliveryDetailResponse detail = getDeliveryDetail(orgHeader, deliveryId);
        return new ReplayOutcome(detail, claim.idempotentReplay());
    }

    public WebhookDispatchBatchResultResponse dispatchDueDeliveriesForTenant(String orgHeader) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.API_INTEGRATION_MANAGE);
        Instant now = clockProvider.now();
        int batchSize = properties.delivery() != null ? properties.delivery().schedulerBatchSize() : 50;
        List<UUID> dueIds = deliveryRepository.findDueDeliveryIdsForOrganization(
                tenant.organizationId(), now, batchSize);
        return executeDeliveryBatch(0, dueIds, now);
    }

    public WebhookDispatchBatchResultResponse dispatchDueDeliveriesGlobally() {
        Instant now = clockProvider.now();
        int batchSize = properties.delivery() != null ? properties.delivery().schedulerBatchSize() : 50;

        int reclaimed = 0;
        for (UUID staleId : deliveryRepository.findStaleProcessingIds(now, batchSize)) {
            if (txHelper.reclaimStaleLease(staleId)) {
                reclaimed++;
            }
        }

        List<UUID> dueIds = deliveryRepository.findDueDeliveryIds(now, batchSize);
        return executeDeliveryBatch(reclaimed, dueIds, now);
    }

    private WebhookDispatchBatchResultResponse executeDeliveryBatch(int reclaimed, List<UUID> dueIds, Instant now) {
        int succeeded = 0;
        int retried = 0;
        int failedPerm = 0;
        int skipped = 0;

        for (UUID deliveryId : dueIds) {
            var outcome = singleExecutor.processDueDelivery(deliveryId);
            switch (outcome) {
                case SUCCEEDED -> succeeded++;
                case RETRY_SCHEDULED -> retried++;
                case FAILED_PERMANENTLY -> failedPerm++;
                case SKIPPED -> skipped++;
            }
        }
        return new WebhookDispatchBatchResultResponse(
                reclaimed, dueIds.size(), succeeded, retried, failedPerm, skipped, now);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<WebhookEndpointResponse> findEndpoint(UUID organizationId, UUID endpointId) {
        return endpointRepository.findByIdAndOrganizationId(endpointId, organizationId)
                .map(endpointService::toDetailedEndpointResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<WebhookDeliveryResponse> findDelivery(UUID organizationId, UUID deliveryId) {
        return deliveryRepository.findByIdAndOrganizationId(deliveryId, organizationId)
                .map(WebhookMapper::toDeliveryResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public long countDeliveriesByStatus(UUID organizationId, WebhookDeliveryStatus status) {
        return deliveryRepository.countByOrganizationIdAndStatus(organizationId, status);
    }

    public record ReplayOutcome(WebhookDeliveryDetailResponse detail, boolean idempotentReplay) {
    }
}
