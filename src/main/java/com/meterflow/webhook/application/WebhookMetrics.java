package com.meterflow.webhook.application;

import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryJpaRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

@Component
public class WebhookMetrics {

    private final Counter eventsCreated;
    private final Counter deliveriesSucceeded;
    private final Counter deliveriesFailed;
    private final Counter deliveryRetries;
    private final Counter deliveryReplays;
    private final Counter signatureFailures;
    private final Timer deliveryDuration;

    public WebhookMetrics(MeterRegistry meterRegistry, WebhookDeliveryJpaRepository deliveryRepository) {
        this.eventsCreated = Counter.builder("meterflow.webhook.events.created")
                .description("Total canonical webhook events persisted")
                .register(meterRegistry);
        Gauge.builder("meterflow.webhook.deliveries.pending",
                        deliveryRepository, WebhookDeliveryJpaRepository::countPendingOrScheduledDeliveries)
                .description("Current count of PENDING or RETRY_SCHEDULED webhook deliveries")
                .register(meterRegistry);
        this.deliveriesSucceeded = Counter.builder("meterflow.webhook.deliveries.succeeded")
                .description("Total successful webhook HTTP deliveries")
                .register(meterRegistry);
        this.deliveriesFailed = Counter.builder("meterflow.webhook.deliveries.failed")
                .description("Total failed webhook delivery attempts")
                .register(meterRegistry);
        this.deliveryRetries = Counter.builder("meterflow.webhook.delivery.retries")
                .description("Total webhook backoff retries scheduled")
                .register(meterRegistry);
        this.deliveryReplays = Counter.builder("meterflow.webhook.delivery.replays")
                .description("Total manual webhook delivery replays triggered")
                .register(meterRegistry);
        this.signatureFailures = Counter.builder("meterflow.webhook.signature.failures")
                .description("Total webhook HMAC signature generation or verification failures")
                .register(meterRegistry);
        this.deliveryDuration = Timer.builder("meterflow.webhook.delivery.duration")
                .description("Duration of outbound webhook delivery attempts")
                .register(meterRegistry);
    }

    public Timer.Sample startSample() { return Timer.start(); }

    public void stopDeliveryTimer(Timer.Sample sample) {
        if (sample != null) sample.stop(deliveryDuration);
    }

    public void recordEventCreated() { eventsCreated.increment(); }
    public void recordDeliverySucceeded() { deliveriesSucceeded.increment(); }
    public void recordDeliveryFailed() { deliveriesFailed.increment(); }
    public void recordRetryScheduled() { deliveryRetries.increment(); }
    public void recordReplay() { deliveryReplays.increment(); }
    public void recordSignatureFailure() { signatureFailures.increment(); }
}
