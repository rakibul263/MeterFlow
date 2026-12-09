package com.meterflow.webhook.application;

import com.meterflow.invoicing.api.InvoiceFinalizedEvent;
import com.meterflow.livespend.api.BudgetThresholdReachedEvent;
import com.meterflow.payments.api.PaymentFailedEvent;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.webhook.api.WebhookEventType;
import com.meterflow.webhook.api.WebhookSecretStatus;
import com.meterflow.webhook.infrastructure.persistence.JdbcWebhookInsertHelper;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointSecretEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointSecretJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookEventEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEventJpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Transforms upstream domain events into immutable versioned webhook event snapshots
 * and fans out durable {@code PENDING} deliveries to active matching endpoints using
 * idempotent PostgreSQL conflict guards.
 */
@Service
public class WebhookEventIngestionService {

    private final WebhookEndpointJpaRepository endpointRepository;
    private final WebhookEndpointSecretJpaRepository secretRepository;
    private final WebhookEventJpaRepository eventRepository;
    private final JdbcWebhookInsertHelper insertHelper;
    private final ObjectMapper objectMapper;
    private final ClockProvider clockProvider;
    private final MeterFlowWebhookProperties properties;
    private final WebhookMetrics metrics;

    public WebhookEventIngestionService(
            WebhookEndpointJpaRepository endpointRepository,
            WebhookEndpointSecretJpaRepository secretRepository,
            WebhookEventJpaRepository eventRepository,
            JdbcWebhookInsertHelper insertHelper,
            ObjectMapper objectMapper,
            ClockProvider clockProvider,
            MeterFlowWebhookProperties properties,
            WebhookMetrics metrics
    ) {
        this.endpointRepository = endpointRepository;
        this.secretRepository = secretRepository;
        this.eventRepository = eventRepository;
        this.insertHelper = insertHelper;
        this.objectMapper = objectMapper;
        this.clockProvider = clockProvider;
        this.properties = properties;
        this.metrics = metrics;
    }

    @Transactional
    public void ingestInvoiceFinalised(InvoiceFinalizedEvent event) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("invoiceId", event.invoiceId().toString());
        data.put("invoiceNumber", event.invoiceNumber());
        data.put("customerId", event.customerId().toString());
        if (event.subscriptionId() != null) {
            data.put("subscriptionId", event.subscriptionId().toString());
        }
        if (event.subscriptionPeriodId() != null) {
            data.put("subscriptionPeriodId", event.subscriptionPeriodId().toString());
        }
        data.put("currency", event.currency().name());
        data.put("subtotalAmount", event.subtotalAmount().toPlainString());
        data.put("taxTotalAmount", event.taxTotalAmount().toPlainString());
        data.put("grandTotalAmount", event.grandTotalAmount().toPlainString());
        data.put("issueDate", event.issueDate().toString());
        data.put("dueDate", event.dueDate().toString());
        data.put("finalizedAt", event.finalizedAt().toString());

        persistEventAndFanOut(
                event.organizationId(),
                event.customerId(),
                event.invoiceId(),
                WebhookEventType.INVOICE_FINALISED,
                event.invoiceId(),
                data,
                event.finalizedAt()
        );
    }

    @Transactional
    public void ingestPaymentFailed(PaymentFailedEvent event) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("paymentId", event.paymentId().toString());
        data.put("attemptId", event.attemptId().toString());
        data.put("customerId", event.customerId().toString());
        data.put("invoiceId", event.invoiceId().toString());
        if (event.subscriptionId() != null) {
            data.put("subscriptionId", event.subscriptionId().toString());
        }
        data.put("amountAttempted", event.amountAttempted().toPlainString());
        data.put("currency", event.currency().name());
        data.put("attemptNumber", event.attemptNumber());
        if (event.retryDayOffset() != null) {
            data.put("retryDayOffset", event.retryDayOffset());
        }
        data.put("failureCode", event.failureCode());
        data.put("failureReason", event.failureReason());
        data.put("failedAt", event.failedAt().toString());

        persistEventAndFanOut(
                event.organizationId(),
                event.customerId(),
                event.eventId(),
                WebhookEventType.PAYMENT_FAILED,
                event.paymentId(),
                data,
                event.failedAt()
        );
    }

    @Transactional
    public void ingestUsageThresholdReached(BudgetThresholdReachedEvent event) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("alertId", event.alertId().toString());
        data.put("budgetId", event.budgetId().toString());
        data.put("budgetName", event.budgetName());
        data.put("scope", event.scope().name());
        data.put("customerId", event.customerId().toString());
        if (event.subscriptionId() != null) {
            data.put("subscriptionId", event.subscriptionId().toString());
        }
        if (event.metricId() != null) {
            data.put("metricId", event.metricId().toString());
        }
        data.put("billingPeriodKey", event.billingPeriodKey());
        data.put("periodStart", event.periodStart().toString());
        data.put("periodEnd", event.periodEnd().toString());
        data.put("thresholdPercent", event.thresholdPercent());
        data.put("consumedAmount", event.consumedAmount().toPlainString());
        data.put("budgetAmount", event.budgetAmount().toPlainString());
        data.put("consumptionPercentage", event.consumptionPercentage().toPlainString());
        data.put("currency", event.currency().name());
        data.put("triggeredAt", event.triggeredAt().toString());

        persistEventAndFanOut(
                event.organizationId(),
                event.customerId(),
                event.alertId(),
                WebhookEventType.USAGE_THRESHOLD_REACHED,
                event.budgetId(),
                data,
                event.triggeredAt()
        );
    }

    private void persistEventAndFanOut(
            UUID organizationId,
            UUID customerId,
            UUID sourceEventId,
            WebhookEventType eventType,
            UUID resourceId,
            Map<String, Object> data,
            Instant occurredAt
    ) {
        Instant now = clockProvider.now();
        String apiVersion = properties.apiVersion() != null ? properties.apiVersion() : "2026-01";
        UUID candidateEventId = UuidV7Generator.next();

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", candidateEventId.toString());
        envelope.put("eventType", eventType.wireName());
        envelope.put("apiVersion", apiVersion);
        envelope.put("occurredAt", occurredAt.toString());
        envelope.put("organizationId", organizationId.toString());
        envelope.put("resourceId", resourceId.toString());
        envelope.put("data", data);

        String rawPayload;
        try {
            rawPayload = objectMapper.writeValueAsString(envelope);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed serializing canonical webhook payload", ex);
        }

        Optional<UUID> insertedEventId = insertHelper.tryInsertWebhookEvent(
                candidateEventId,
                organizationId,
                customerId,
                sourceEventId,
                eventType,
                apiVersion,
                resourceId,
                rawPayload,
                occurredAt,
                now
        );

        UUID eventId = insertedEventId.orElseGet(() -> eventRepository
                .findByOrganizationIdAndSourceEventIdAndEventType(organizationId, sourceEventId, eventType)
                .map(WebhookEventEntity::getId)
                .orElse(null));
        if (eventId == null) {
            return;
        }
        if (insertedEventId.isPresent()) {
            metrics.recordEventCreated();
        }

        List<WebhookEndpointEntity> endpoints = endpointRepository.findMatchingActiveEndpoints(
                organizationId, customerId, eventType.wireName());
        for (WebhookEndpointEntity endpoint : endpoints) {
            Optional<WebhookEndpointSecretEntity> activeSecret = secretRepository
                    .findByWebhookEndpointIdAndStatus(endpoint.getId(), WebhookSecretStatus.ACTIVE);
            if (activeSecret.isEmpty()) {
                continue;
            }
            insertHelper.tryInsertWebhookDelivery(
                    organizationId,
                    eventId,
                    endpoint.getId(),
                    activeSecret.get().getId(),
                    eventType,
                    now,
                    now
            );
        }
    }
}
