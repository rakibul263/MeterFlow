package com.meterflow.webhook.application;

import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.webhook.api.WebhookAttemptTriggerType;
import com.meterflow.webhook.api.WebhookDeliveryStatus;
import com.meterflow.webhook.api.WebhookEventType;
import com.meterflow.webhook.api.WebhookRetryDecision;
import com.meterflow.webhook.api.WebhookSecretStatus;
import com.meterflow.webhook.domain.WebhookDeliveryStateMachine;
import com.meterflow.webhook.domain.WebhookErrorCode;
import com.meterflow.webhook.domain.WebhookException;
import com.meterflow.webhook.domain.WebhookHmacSigner;
import com.meterflow.webhook.domain.WebhookRetryPolicy;
import com.meterflow.webhook.infrastructure.AesGcmSecretEncryptor;
import com.meterflow.webhook.infrastructure.WebhookHttpTransport;
import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryAttemptEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryAttemptJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointSecretEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointSecretJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookEventEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEventJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookReplayRecordEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookReplayRecordJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Short-transaction persistence boundary splitting claim/sign-prep (TX1) and attempt completion (TX2)
 * so no database locks remain held while calling customer webhook servers.
 */
@Service
public class WebhookDeliveryTransactionHelper {

    private final JdbcTemplate jdbcTemplate;
    private final WebhookDeliveryJpaRepository deliveryRepository;
    private final WebhookDeliveryAttemptJpaRepository attemptRepository;
    private final WebhookReplayRecordJpaRepository replayRepository;
    private final WebhookEndpointJpaRepository endpointRepository;
    private final WebhookEndpointSecretJpaRepository secretRepository;
    private final WebhookEventJpaRepository eventRepository;
    private final WebhookDeliveryStateMachine stateMachine;
    private final WebhookRetryPolicy retryPolicy;
    private final WebhookHmacSigner hmacSigner;
    private final AesGcmSecretEncryptor encryptor;
    private final AuditRecorder auditRecorder;
    private final ClockProvider clockProvider;
    private final MeterFlowWebhookProperties properties;
    private final WebhookMetrics metrics;

    public WebhookDeliveryTransactionHelper(
            JdbcTemplate jdbcTemplate,
            WebhookDeliveryJpaRepository deliveryRepository,
            WebhookDeliveryAttemptJpaRepository attemptRepository,
            WebhookReplayRecordJpaRepository replayRepository,
            WebhookEndpointJpaRepository endpointRepository,
            WebhookEndpointSecretJpaRepository secretRepository,
            WebhookEventJpaRepository eventRepository,
            WebhookDeliveryStateMachine stateMachine,
            WebhookRetryPolicy retryPolicy,
            WebhookHmacSigner hmacSigner,
            AesGcmSecretEncryptor encryptor,
            AuditRecorder auditRecorder,
            ClockProvider clockProvider,
            MeterFlowWebhookProperties properties,
            WebhookMetrics metrics
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.deliveryRepository = deliveryRepository;
        this.attemptRepository = attemptRepository;
        this.replayRepository = replayRepository;
        this.endpointRepository = endpointRepository;
        this.secretRepository = secretRepository;
        this.eventRepository = eventRepository;
        this.stateMachine = stateMachine;
        this.retryPolicy = retryPolicy;
        this.hmacSigner = hmacSigner;
        this.encryptor = encryptor;
        this.auditRecorder = auditRecorder;
        this.clockProvider = clockProvider;
        this.properties = properties;
        this.metrics = metrics;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean reclaimStaleLease(UUID deliveryId) {
        Instant now = clockProvider.now();
        Optional<WebhookDeliveryEntity> staleOpt = deliveryRepository.claimStaleProcessingById(deliveryId, now);
        if (staleOpt.isEmpty()) {
            return false;
        }
        WebhookDeliveryEntity stale = staleOpt.get();
        stale.reclaimStaleLease(now);
        deliveryRepository.saveAndFlush(stale);
        metrics.recordRetryScheduled();
        return true;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ClaimOutcome claimDueDelivery(UUID deliveryId) {
        Instant now = clockProvider.now();
        Optional<WebhookDeliveryEntity> opt = deliveryRepository.claimDueById(deliveryId, now);
        if (opt.isEmpty()) {
            return ClaimOutcome.ofSkipped();
        }
        WebhookDeliveryEntity delivery = opt.get();
        WebhookDeliveryStatus priorStatus = delivery.getStatus();

        WebhookEndpointEntity endpoint = endpointRepository.findById(delivery.getWebhookEndpointId()).orElse(null);
        if (endpoint == null || !endpoint.isActive()) {
            stateMachine.assertTransitionAllowed(priorStatus, WebhookDeliveryStatus.CANCELLED);
            delivery.markCancelled("Webhook endpoint is deactivated; skipping automatic dispatch", now);
            deliveryRepository.saveAndFlush(delivery);
            return ClaimOutcome.ofSkipped();
        }

        WebhookEndpointSecretEntity secret = resolveSecretForAutomaticDispatch(delivery, endpoint, now);
        if (secret == null) {
            stateMachine.assertTransitionAllowed(priorStatus, WebhookDeliveryStatus.CANCELLED);
            delivery.markCancelled("No usable signing secret found for endpoint", now);
            deliveryRepository.saveAndFlush(delivery);
            return ClaimOutcome.ofSkipped();
        }

        WebhookEventEntity event = eventRepository.findById(delivery.getWebhookEventId()).orElseThrow();
        WebhookAttemptTriggerType trigger = delivery.getAttemptCount() == 0
                ? WebhookAttemptTriggerType.AUTOMATIC
                : WebhookAttemptTriggerType.BACKOFF_RETRY;

        stateMachine.assertTransitionAllowed(priorStatus, WebhookDeliveryStatus.PROCESSING);
        Duration lease = properties.delivery() != null ? properties.delivery().processingLease() : Duration.ofMinutes(2);
        int attemptNum = delivery.beginAttempt(secret.getId(), now, now.plus(lease));
        deliveryRepository.saveAndFlush(delivery);

        String signatureHeader;
        long timestampEpoch = now.getEpochSecond();
        try {
            String plaintext = encryptor.decrypt(secret.getEncryptedSecret());
            signatureHeader = hmacSigner.formatSignatureHeader(plaintext, timestampEpoch, event.getRawPayload());
        } catch (RuntimeException ex) {
            metrics.recordSignatureFailure();
            throw ex;
        }

        return ClaimOutcome.ofClaimed(new DispatchedAttemptPlan(
                UuidV7Generator.next(),
                delivery.getId(),
                delivery.getOrganizationId(),
                endpoint.getId(),
                endpoint.getUrl(),
                event.getId(),
                event.getEventType(),
                event.getRawPayload(),
                attemptNum,
                trigger,
                secret.getSecretVersion(),
                timestampEpoch,
                signatureHeader,
                now
        ));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ClaimOutcome claimForManualReplay(
            UUID organizationId,
            UUID deliveryId,
            String idempotencyKey,
            String reason,
            UUID actorUserId,
            String actorRole,
            String actorIdentity,
            String clientIp
    ) {
        Instant now = clockProvider.now();
        String trimmedReason = reason.trim();
        String sanitizedKey = sanitizeKey(idempotencyKey);

        if (sanitizedKey != null) {
            jdbcTemplate.queryForObject(
                    "SELECT pg_advisory_xact_lock(hashtext(?))",
                    Object.class,
                    "WH_REPLAY:" + organizationId + ":" + sanitizedKey
            );
            Optional<WebhookReplayRecordEntity> existingReplay = replayRepository
                    .findByOrganizationIdAndIdempotencyKey(organizationId, sanitizedKey);
            if (existingReplay.isPresent()) {
                WebhookReplayRecordEntity prev = existingReplay.get();
                if (!prev.getWebhookDeliveryId().equals(deliveryId)
                        || !prev.getReason().equals(trimmedReason)) {
                    throw new WebhookException(
                            WebhookErrorCode.IDEMPOTENCY_CONFLICT,
                            "Idempotency-Key '" + sanitizedKey + "' was already used for a different replay request."
                    );
                }
                return ClaimOutcome.ofIdempotentReplay();
            }
        }

        WebhookDeliveryEntity delivery = deliveryRepository
                .findForUpdateByIdAndOrganizationId(deliveryId, organizationId)
                .orElseThrow(() -> new WebhookException(
                        WebhookErrorCode.DELIVERY_NOT_FOUND, "Webhook delivery " + deliveryId + " was not found."));

        if (delivery.getStatus() == WebhookDeliveryStatus.PROCESSING) {
            throw new WebhookException(
                    WebhookErrorCode.REPLAY_IN_PROGRESS,
                    "Webhook delivery is currently in PROCESSING state; retry replay momentarily."
            );
        }

        WebhookEndpointEntity endpoint = endpointRepository
                .findByIdAndOrganizationId(delivery.getWebhookEndpointId(), organizationId)
                .orElseThrow(() -> new WebhookException(
                        WebhookErrorCode.ENDPOINT_NOT_FOUND, "Webhook endpoint missing for delivery."));

        if (!endpoint.isActive()) {
            throw new WebhookException(
                    WebhookErrorCode.ENDPOINT_INACTIVE,
                    "Webhook endpoint is deactivated; reactivate the endpoint before manual replay."
            );
        }

        WebhookEndpointSecretEntity activeSecret = secretRepository
                .findByWebhookEndpointIdAndStatus(endpoint.getId(), WebhookSecretStatus.ACTIVE)
                .orElseThrow(() -> new WebhookException(
                        WebhookErrorCode.ENDPOINT_INACTIVE,
                        "No ACTIVE signing secret configured on webhook endpoint."
                ));

        WebhookEventEntity event = eventRepository.findById(delivery.getWebhookEventId()).orElseThrow();
        stateMachine.assertTransitionAllowed(delivery.getStatus(), WebhookDeliveryStatus.PROCESSING);
        Duration lease = properties.delivery() != null ? properties.delivery().processingLease() : Duration.ofMinutes(2);
        int attemptNum = delivery.beginAttempt(activeSecret.getId(), now, now.plus(lease));
        deliveryRepository.saveAndFlush(delivery);

        UUID attemptId = UuidV7Generator.next();
        replayRepository.saveAndFlush(new WebhookReplayRecordEntity(
                UuidV7Generator.next(),
                organizationId,
                deliveryId,
                event.getId(),
                attemptId,
                actorUserId,
                actorIdentity,
                trimmedReason,
                sanitizedKey,
                now
        ));

        auditRecorder.record(new AuditEventCommand(
                actorUserId,
                actorRole,
                organizationId,
                "WEBHOOK_DELIVERY_MANUAL_REPLAY",
                "WEBHOOK_DELIVERY",
                deliveryId,
                Map.of("reason", trimmedReason, "attemptNumber", attemptNum, "secretVersion", activeSecret.getSecretVersion()),
                clientIp
        ));
        metrics.recordReplay();

        long timestampEpoch = now.getEpochSecond();
        String plaintext = encryptor.decrypt(activeSecret.getEncryptedSecret());
        String signatureHeader = hmacSigner.formatSignatureHeader(plaintext, timestampEpoch, event.getRawPayload());

        return ClaimOutcome.ofClaimed(new DispatchedAttemptPlan(
                attemptId,
                deliveryId,
                organizationId,
                endpoint.getId(),
                endpoint.getUrl(),
                event.getId(),
                event.getEventType(),
                event.getRawPayload(),
                attemptNum,
                WebhookAttemptTriggerType.MANUAL_REPLAY,
                activeSecret.getSecretVersion(),
                timestampEpoch,
                signatureHeader,
                now
        ));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public WebhookRetryDecision completeAttempt(DispatchedAttemptPlan plan, WebhookHttpTransport.TransportResult result) {
        Instant now = clockProvider.now();
        WebhookDeliveryEntity delivery = deliveryRepository
                .findForUpdateByIdAndOrganizationId(plan.deliveryId(), plan.organizationId())
                .orElseThrow();
        WebhookEndpointEntity endpoint = endpointRepository
                .findForUpdateByIdAndOrganizationId(plan.endpointId(), plan.organizationId())
                .orElse(null);

        var deliveryCfg = properties.delivery();
        int maxAttempts = deliveryCfg != null ? deliveryCfg.maxAttempts() : 7;
        // For manual replays on exhausted deliveries, still allow the explicit replay to succeed cleanly without scheduling automatic retries beyond cap
        WebhookRetryPolicy.RetryClassification classification = retryPolicy.evaluateOutcome(
                plan.attemptNumber(),
                maxAttempts,
                result.httpStatus(),
                result.failureCategory(),
                result.retryAfterSeconds(),
                deliveryCfg != null ? deliveryCfg.retryBackoffSeconds() : WebhookRetryPolicy.DEFAULT_BACKOFF_SECONDS,
                deliveryCfg != null ? deliveryCfg.minRetryAfterSeconds() : 1L,
                deliveryCfg != null ? deliveryCfg.maxRetryAfterSeconds() : 86400L,
                now
        );

        String failureReason = result.failureDetail() != null
                ? result.failureDetail()
                : (result.httpStatus() != null && (result.httpStatus() < 200 || result.httpStatus() >= 300)
                ? "HTTP " + result.httpStatus() + (result.responseExcerpt() != null ? ": " + result.responseExcerpt() : "")
                : null);

        if (classification.decision() == WebhookRetryDecision.SUCCEEDED) {
            stateMachine.assertTransitionAllowed(delivery.getStatus(), WebhookDeliveryStatus.SUCCEEDED);
            delivery.markSucceeded(result.httpStatus(), now);
            if (endpoint != null) {
                endpoint.recordDeliverySuccess(now);
                endpointRepository.saveAndFlush(endpoint);
            }
            metrics.recordDeliverySucceeded();
        } else if (classification.decision() == WebhookRetryDecision.RETRY_SCHEDULED
                && plan.triggerType() != WebhookAttemptTriggerType.MANUAL_REPLAY) {
            stateMachine.assertTransitionAllowed(delivery.getStatus(), WebhookDeliveryStatus.RETRY_SCHEDULED);
            delivery.markRetryScheduled(
                    result.httpStatus(), classification.category(), failureReason, classification.nextRetryAt(), now);
            if (endpoint != null) {
                endpoint.recordDeliveryFailure(now);
                endpointRepository.saveAndFlush(endpoint);
            }
            metrics.recordDeliveryFailed();
            metrics.recordRetryScheduled();
        } else {
            // Permanent failure OR manual replay failed after exhausting max automatic attempts
            WebhookRetryDecision finalDecision = WebhookRetryDecision.FAILED_PERMANENTLY;
            stateMachine.assertTransitionAllowed(delivery.getStatus(), WebhookDeliveryStatus.FAILED_PERMANENTLY);
            delivery.markFailedPermanently(result.httpStatus(), classification.category(), failureReason, now);
            if (endpoint != null) {
                endpoint.recordDeliveryFailure(now);
                endpointRepository.saveAndFlush(endpoint);
            }
            metrics.recordDeliveryFailed();
            classification = new WebhookRetryPolicy.RetryClassification(
                    classification.category(), finalDecision, null);
        }

        deliveryRepository.saveAndFlush(delivery);

        attemptRepository.saveAndFlush(new WebhookDeliveryAttemptEntity(
                plan.attemptId(),
                plan.organizationId(),
                plan.deliveryId(),
                plan.attemptNumber(),
                plan.triggerType(),
                plan.secretVersionUsed(),
                plan.timestampEpochSeconds(),
                plan.signatureHeader(),
                result.httpStatus(),
                (int) Math.min(Integer.MAX_VALUE, Math.max(0L, result.durationMs())),
                result.responseExcerpt(),
                classification.category(),
                classification.decision(),
                classification.nextRetryAt(),
                plan.requestedAt(),
                now
        ));

        return classification.decision();
    }

    private WebhookEndpointSecretEntity resolveSecretForAutomaticDispatch(
            WebhookDeliveryEntity delivery,
            WebhookEndpointEntity endpoint,
            Instant now
    ) {
        Optional<WebhookEndpointSecretEntity> pinnedOpt = secretRepository.findById(delivery.getSigningSecretId());
        if (pinnedOpt.isPresent()) {
            WebhookEndpointSecretEntity pinned = pinnedOpt.get();
            if (pinned.getStatus() == WebhookSecretStatus.ACTIVE) {
                return pinned;
            }
            if (pinned.getStatus() == WebhookSecretStatus.GRACE
                    && (pinned.getGraceExpiresAt() == null || pinned.getGraceExpiresAt().isAfter(now))) {
                return pinned;
            }
        }
        return secretRepository.findByWebhookEndpointIdAndStatus(endpoint.getId(), WebhookSecretStatus.ACTIVE)
                .orElse(null);
    }

    private static String sanitizeKey(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 128) {
            throw new IllegalArgumentException("Idempotency-Key must not exceed 128 characters.");
        }
        return trimmed;
    }

    public record ClaimOutcome(boolean claimed, boolean idempotentReplay, DispatchedAttemptPlan plan) {
        public static ClaimOutcome ofClaimed(DispatchedAttemptPlan plan) {
            return new ClaimOutcome(true, false, plan);
        }

        public static ClaimOutcome ofSkipped() {
            return new ClaimOutcome(false, false, null);
        }

        public static ClaimOutcome ofIdempotentReplay() {
            return new ClaimOutcome(false, true, null);
        }
    }

    public record DispatchedAttemptPlan(
            UUID attemptId,
            UUID deliveryId,
            UUID organizationId,
            UUID endpointId,
            String url,
            UUID eventId,
            WebhookEventType eventType,
            String rawPayload,
            int attemptNumber,
            WebhookAttemptTriggerType triggerType,
            int secretVersionUsed,
            long timestampEpochSeconds,
            String signatureHeader,
            Instant requestedAt
    ) {
    }
}
