package com.meterflow.metering.application;

import com.meterflow.metering.api.AggregationRunStatus;
import com.meterflow.metering.api.AggregationRunType;
import com.meterflow.metering.domain.AggregatableUsageRecord;
import com.meterflow.metering.domain.AggregationCheckpoint;
import com.meterflow.metering.infrastructure.AggregationCheckpointJpaRepository;
import com.meterflow.metering.infrastructure.JdbcAggregationStore;
import com.meterflow.shared.api.ClockProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Restart-safe catch-up worker advancing a durable keyset checkpoint across any
 * remaining {@code PENDING} raw usage events left after transient outages or outbox restarts.
 */
@Service
public class AggregationCatchupService {

    public static final String GLOBAL_CHECKPOINT_KEY = "GLOBAL_PENDING_USAGE_EVENTS";
    private static final Logger log = LoggerFactory.getLogger(AggregationCatchupService.class);

    private final MeterFlowAggregationProperties properties;
    private final JdbcAggregationStore aggregationStore;
    private final AggregationCheckpointJpaRepository checkpointRepository;
    private final IncrementalAggregationService incrementalAggregationService;
    private final RunAuditService runAuditService;
    private final AggregationMetrics metrics;
    private final ClockProvider clockProvider;

    public AggregationCatchupService(
            MeterFlowAggregationProperties properties,
            JdbcAggregationStore aggregationStore,
            AggregationCheckpointJpaRepository checkpointRepository,
            IncrementalAggregationService incrementalAggregationService,
            RunAuditService runAuditService,
            AggregationMetrics metrics,
            ClockProvider clockProvider
    ) {
        this.properties = properties;
        this.aggregationStore = aggregationStore;
        this.checkpointRepository = checkpointRepository;
        this.incrementalAggregationService = incrementalAggregationService;
        this.runAuditService = runAuditService;
        this.metrics = metrics;
        this.clockProvider = clockProvider;
    }

    public int runCatchupPass() {
        List<AggregatableUsageRecord> pending = aggregationStore.fetchPendingEventsPage(
                null, null, properties.catchupBatchSize());
        metrics.setPendingEventsCount(aggregationStore.countPendingRawEvents());
        if (pending.isEmpty()) {
            return 0;
        }

        var run = runAuditService.startRun(
                null, AggregationRunType.INCREMENTAL_CATCHUP, null, null, null, null, null);
        long processed = 0;
        long skipped = 0;
        Instant lastTs = null;
        UUID lastId = null;

        try {
            for (AggregatableUsageRecord rec : pending) {
                boolean applied = incrementalAggregationService.processRecord(rec);
                if (applied) {
                    processed++;
                } else {
                    skipped++;
                }
                lastTs = rec.ingestedAt();
                lastId = rec.eventId();
            }
            if (lastTs != null && lastId != null) {
                saveCheckpoint(lastTs, lastId, run.getId());
            }
            runAuditService.completeRun(run.getId(), processed, skipped, 0L, List.of());
            metrics.recordRun(AggregationRunType.INCREMENTAL_CATCHUP, AggregationRunStatus.COMPLETED);
            metrics.setPendingEventsCount(aggregationStore.countPendingRawEvents());
            return (int) processed;
        } catch (Exception ex) {
            runAuditService.failRun(run.getId(), ex.getMessage());
            metrics.recordRun(AggregationRunType.INCREMENTAL_CATCHUP, AggregationRunStatus.FAILED);
            log.warn("Catchup runId={} aborted: {}", run.getId(), ex.getMessage());
            throw ex;
        }
    }

    @Transactional
    protected void saveCheckpoint(Instant lastIngestedAt, UUID lastEventId, UUID runId) {
        Instant now = clockProvider.now();
        AggregationCheckpoint checkpoint = checkpointRepository.findById(GLOBAL_CHECKPOINT_KEY)
                .orElseGet(() -> new AggregationCheckpoint(GLOBAL_CHECKPOINT_KEY, now));
        checkpoint.advance(lastIngestedAt, lastEventId, runId, now);
        checkpointRepository.save(checkpoint);
    }
}

@Configuration
@EnableScheduling
@ConditionalOnProperty(
        name = "meterflow.aggregation.catchup-scheduler-enabled",
        havingValue = "true",
        matchIfMissing = true
)
class AggregationCatchupScheduler {

    private final AggregationCatchupService catchupService;

    AggregationCatchupScheduler(AggregationCatchupService catchupService) {
        this.catchupService = catchupService;
    }

    @Scheduled(fixedDelayString = "${meterflow.aggregation.catchup-fixed-delay-ms:2000}")
    public void pollPendingEvents() {
        catchupService.runCatchupPass();
    }
}
