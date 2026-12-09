package com.meterflow.webhook.application;

import com.meterflow.webhook.api.WebhookFailureCategory;
import com.meterflow.webhook.api.WebhookRetryDecision;
import com.meterflow.webhook.infrastructure.WebhookHttpTransport;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Orchestrates safe asynchronous webhook HTTP delivery across short TX1 claim,
 * non-transactional HTTP/SSRF dispatch, and short TX2 completion persistence.
 */
@Service
public class SingleWebhookDeliveryExecutor {

    private static final Logger log = LoggerFactory.getLogger(SingleWebhookDeliveryExecutor.class);

    private final WebhookDeliveryTransactionHelper txHelper;
    private final WebhookHttpTransport httpTransport;
    private final MeterFlowWebhookProperties properties;
    private final WebhookMetrics metrics;

    public SingleWebhookDeliveryExecutor(
            WebhookDeliveryTransactionHelper txHelper,
            WebhookHttpTransport httpTransport,
            MeterFlowWebhookProperties properties,
            WebhookMetrics metrics
    ) {
        this.txHelper = txHelper;
        this.httpTransport = httpTransport;
        this.properties = properties;
        this.metrics = metrics;
    }

    public DispatchOutcome processDueDelivery(UUID deliveryId) {
        var claim = txHelper.claimDueDelivery(deliveryId);
        if (!claim.claimed() || claim.plan() == null) {
            return DispatchOutcome.SKIPPED;
        }
        return executePlanOutsideTx(claim.plan());
    }

    public void executeManualReplayPlan(WebhookDeliveryTransactionHelper.DispatchedAttemptPlan plan) {
        executePlanOutsideTx(plan);
    }

    private DispatchOutcome executePlanOutsideTx(WebhookDeliveryTransactionHelper.DispatchedAttemptPlan plan) {
        Timer.Sample sample = metrics.startSample();
        try {
            var sec = properties.security();
            WebhookHttpTransport.TransportResult result;
            try {
                result = httpTransport.dispatch(new WebhookHttpTransport.TransportRequest(
                        plan.deliveryId(),
                        plan.eventId(),
                        plan.eventType(),
                        plan.url(),
                        plan.rawPayload(),
                        plan.timestampEpochSeconds(),
                        plan.signatureHeader(),
                        sec.requireHttps(),
                        sec.allowPrivateTargets(),
                        sec.connectTimeout(),
                        sec.readTimeout(),
                        sec.maxResponseBytes()
                ));
            } catch (RuntimeException ex) {
                log.warn("Unexpected webhook transport exception for delivery {}: {}",
                        plan.deliveryId(), ex.getMessage());
                result = new WebhookHttpTransport.TransportResult(
                        null,
                        WebhookFailureCategory.CONNECTION_ERROR,
                        null,
                        null,
                        0L,
                        ex.getMessage() != null ? ex.getMessage() : "Transport failure"
                );
            }

            WebhookRetryDecision decision = txHelper.completeAttempt(plan, result);
            return switch (decision) {
                case SUCCEEDED -> DispatchOutcome.SUCCEEDED;
                case RETRY_SCHEDULED -> DispatchOutcome.RETRY_SCHEDULED;
                case FAILED_PERMANENTLY, NONE -> DispatchOutcome.FAILED_PERMANENTLY;
            };
        } finally {
            metrics.stopDeliveryTimer(sample);
        }
    }

    public enum DispatchOutcome {
        SUCCEEDED,
        RETRY_SCHEDULED,
        FAILED_PERMANENTLY,
        SKIPPED
    }
}
