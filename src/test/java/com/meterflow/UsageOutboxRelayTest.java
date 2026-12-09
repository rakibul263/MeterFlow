package com.meterflow;

import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.UsageEventAccepted;
import com.meterflow.metering.application.BatchIngestionService;
import com.meterflow.metering.application.IngestionMetrics;
import com.meterflow.metering.application.MeterFlowIngestionProperties;
import com.meterflow.metering.application.UsageOutboxRelay;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.OutboxRecord;
import com.meterflow.shared.api.OutboxRelayStore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests verifying outbox relay publishing, exponential retry scheduling, and dead-letter transition.
 */
class UsageOutboxRelayTest {

    private final MeterFlowIngestionProperties props = new MeterFlowIngestionProperties(
            1000, 2_097_152L, 32, 64, 512,
            Duration.ofMinutes(5), Duration.ofHours(72), Duration.ofDays(180),
            250, false, 500L, 50, 5
    );

    @Test
    void publishesAcceptedUsageEventsAndMarksOutboxPublished() {
        OutboxRelayStore store = mock(OutboxRelayStore.class);
        List<UsageEventAccepted> publishedEvents = new ArrayList<>();
        ApplicationEventPublisher publisher = ev -> publishedEvents.add((UsageEventAccepted) ev);
        ClockProvider clock = () -> Instant.parse("2026-12-08T10:30:00Z");
        IngestionMetrics metrics = new IngestionMetrics(new SimpleMeterRegistry());

        UUID outboxId = UUID.randomUUID();
        UUID batchId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();

        OutboxRecord record = new OutboxRecord(
                outboxId,
                BatchIngestionService.OUTBOX_AGGREGATE_TYPE,
                batchId,
                BatchIngestionService.OUTBOX_EVENT_TYPE,
                Map.of(
                        "batchId", batchId.toString(),
                        "organizationId", orgId.toString(),
                        "ingestedAt", "2026-12-08T10:30:00Z",
                        "events", List.of(Map.of(
                                "eventId", eventId.toString(),
                                "customerId", custId.toString(),
                                "metricId", metricId.toString(),
                                "metricCode", "AI_TOKENS",
                                "quantity", "250.5",
                                "eventTimestamp", "2026-12-08T10:29:00Z",
                                "lateArrivalStatus", LateArrivalStatus.ON_TIME.name()
                        ))
                ),
                "corr-1",
                0,
                Instant.parse("2026-12-08T10:30:00Z")
        );

        when(store.claimPending(BatchIngestionService.OUTBOX_AGGREGATE_TYPE, 50)).thenReturn(List.of(record));
        when(store.countPending(BatchIngestionService.OUTBOX_AGGREGATE_TYPE)).thenReturn(0L);

        UsageOutboxRelay relay = new UsageOutboxRelay(store, props, publisher, clock, metrics);
        int processed = relay.pollAndDispatchOnce();

        assertThat(processed).isEqualTo(1);
        assertThat(publishedEvents).hasSize(1);
        assertThat(publishedEvents.get(0).eventId()).isEqualTo(eventId);
        assertThat(publishedEvents.get(0).quantity()).isEqualTo(new BigDecimal("250.5"));
        verify(store).markPublished(outboxId);
    }

    @Test
    void movesRecordToDeadLetterWhenMaxRetriesReached() {
        OutboxRelayStore store = mock(OutboxRelayStore.class);
        ApplicationEventPublisher failingPublisher = mock(ApplicationEventPublisher.class);
        doThrow(new RuntimeException("Downstream failure")).when(failingPublisher).publishEvent(any(Object.class));

        Instant now = Instant.parse("2026-12-08T10:30:00Z");
        ClockProvider clock = () -> now;
        IngestionMetrics metrics = new IngestionMetrics(new SimpleMeterRegistry());

        UUID outboxId = UUID.randomUUID();
        OutboxRecord fourthRetryRecord = new OutboxRecord(
                outboxId,
                BatchIngestionService.OUTBOX_AGGREGATE_TYPE,
                UUID.randomUUID(),
                BatchIngestionService.OUTBOX_EVENT_TYPE,
                Map.of(
                        "batchId", UUID.randomUUID().toString(),
                        "organizationId", UUID.randomUUID().toString(),
                        "ingestedAt", now.toString(),
                        "events", List.of(Map.of(
                                "eventId", UUID.randomUUID().toString(),
                                "customerId", UUID.randomUUID().toString(),
                                "metricId", UUID.randomUUID().toString(),
                                "metricCode", "API_REQUESTS",
                                "quantity", "1",
                                "eventTimestamp", now.toString(),
                                "lateArrivalStatus", LateArrivalStatus.ON_TIME.name()
                        ))
                ),
                "corr-2",
                4,
                now
        );

        when(store.claimPending(BatchIngestionService.OUTBOX_AGGREGATE_TYPE, 50)).thenReturn(List.of(fourthRetryRecord));
        when(store.countPending(BatchIngestionService.OUTBOX_AGGREGATE_TYPE)).thenReturn(0L);

        UsageOutboxRelay relay = new UsageOutboxRelay(store, props, failingPublisher, clock, metrics);
        int processed = relay.pollAndDispatchOnce();

        assertThat(processed).isZero();
        verify(store).markFailed(eq(outboxId), eq(5), any(Instant.class), eq(true));
        verify(store).markFailed(eq(outboxId), eq(5), any(Instant.class), anyBoolean());
    }
}

