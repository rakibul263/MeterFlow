package com.meterflow.metering.application;

import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.UsageEventAccepted;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.OutboxRecord;
import com.meterflow.shared.api.OutboxRelayStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reliable retryable outbox worker polling {@code outbox_events} after database commit
 * and emitting {@link UsageEventAccepted} domain events for future downstream consumers.
 */
@Service
public class UsageOutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(UsageOutboxRelay.class);
    private static final Duration[] BACKOFF_STEPS = {
            Duration.ofSeconds(5),
            Duration.ofSeconds(30),
            Duration.ofMinutes(2),
            Duration.ofMinutes(10),
            Duration.ofMinutes(30)
    };

    private final OutboxRelayStore outboxRelayStore;
    private final MeterFlowIngestionProperties properties;
    private final ApplicationEventPublisher eventPublisher;
    private final ClockProvider clockProvider;
    private final IngestionMetrics ingestionMetrics;

    public UsageOutboxRelay(
            OutboxRelayStore outboxRelayStore,
            MeterFlowIngestionProperties properties,
            ApplicationEventPublisher eventPublisher,
            ClockProvider clockProvider,
            IngestionMetrics ingestionMetrics
    ) {
        this.outboxRelayStore = outboxRelayStore;
        this.properties = properties;
        this.eventPublisher = eventPublisher;
        this.clockProvider = clockProvider;
        this.ingestionMetrics = ingestionMetrics;
    }

    public int pollAndDispatchOnce() {
        List<OutboxRecord> claimed = outboxRelayStore.claimPending(
                BatchIngestionService.OUTBOX_AGGREGATE_TYPE,
                properties.outboxRelayBatchSize()
        );
        int publishedCount = 0;

        for (OutboxRecord record : claimed) {
            try {
                dispatchRecord(record);
                outboxRelayStore.markPublished(record.id());
                publishedCount++;
            } catch (Exception ex) {
                int nextRetry = record.retryCount() + 1;
                boolean deadLetter = nextRetry >= properties.outboxMaxRetries();
                Duration backoff = BACKOFF_STEPS[Math.min(record.retryCount(), BACKOFF_STEPS.length - 1)];
                Instant nextAttempt = clockProvider.now().plus(backoff);
                outboxRelayStore.markFailed(record.id(), nextRetry, nextAttempt, deadLetter);
                log.warn("Failed dispatching outboxId={} retryCount={} deadLetter={}",
                        record.id(), nextRetry, deadLetter, ex);
            }
        }

        long remaining = outboxRelayStore.countPending(BatchIngestionService.OUTBOX_AGGREGATE_TYPE);
        ingestionMetrics.setPendingOutboxCount(remaining);
        return publishedCount;
    }

    @SuppressWarnings("unchecked")
    private void dispatchRecord(OutboxRecord record) {
        Map<String, Object> payload = record.payload();
        UUID batchId = UUID.fromString(String.valueOf(payload.get("batchId")));
        UUID organizationId = UUID.fromString(String.valueOf(payload.get("organizationId")));
        Instant ingestedAt = Instant.parse(String.valueOf(payload.get("ingestedAt")));
        Object rawEvents = payload.get("events");
        if (!(rawEvents instanceof List<?> eventsList)) {
            return;
        }
        for (Object item : eventsList) {
            if (item instanceof Map<?, ?> rawMap) {
                Map<String, Object> ev = (Map<String, Object>) rawMap;
                eventPublisher.publishEvent(new UsageEventAccepted(
                        UUID.fromString(String.valueOf(ev.get("eventId"))),
                        organizationId,
                        UUID.fromString(String.valueOf(ev.get("customerId"))),
                        UUID.fromString(String.valueOf(ev.get("metricId"))),
                        String.valueOf(ev.get("metricCode")),
                        new BigDecimal(String.valueOf(ev.get("quantity"))),
                        Instant.parse(String.valueOf(ev.get("eventTimestamp"))),
                        ingestedAt,
                        LateArrivalStatus.valueOf(String.valueOf(ev.get("lateArrivalStatus"))),
                        batchId
                ));
            }
        }
    }
}
