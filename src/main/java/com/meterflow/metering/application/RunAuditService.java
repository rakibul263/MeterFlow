package com.meterflow.metering.application;

import com.meterflow.metering.api.AggregationRunType;
import com.meterflow.metering.api.ReconciliationMismatchDto;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.metering.domain.AggregationRun;
import com.meterflow.metering.infrastructure.AggregationRunJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.UuidV7Generator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Isolates {@link AggregationRun} status transitions in independent {@code REQUIRES_NEW} transactions
 * so failure diagnostics persist cleanly even when a recomputation transaction rolls back.
 */
@Service
public class RunAuditService {

    private final AggregationRunJpaRepository runRepository;
    private final ClockProvider clockProvider;

    public RunAuditService(AggregationRunJpaRepository runRepository, ClockProvider clockProvider) {
        this.runRepository = runRepository;
        this.clockProvider = clockProvider;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AggregationRun startRun(
            UUID organizationId,
            AggregationRunType runType,
            UUID targetCustomerId,
            UUID targetMetricId,
            WindowGranularity granularity,
            Instant windowStart,
            Instant windowEnd
    ) {
        AggregationRun run = new AggregationRun(
                UuidV7Generator.next(),
                organizationId,
                runType,
                targetCustomerId,
                targetMetricId,
                granularity,
                windowStart,
                windowEnd,
                clockProvider.now()
        );
        return runRepository.saveAndFlush(run);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AggregationRun completeRun(
            UUID runId,
            long eventsProcessed,
            long eventsSkipped,
            long eventsCorrected,
            List<ReconciliationMismatchDto> mismatches
    ) {
        AggregationRun run = runRepository.findById(runId).orElseThrow();
        run.markCompleted(eventsProcessed, eventsSkipped, eventsCorrected, mismatches, clockProvider.now());
        return runRepository.saveAndFlush(run);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failRun(UUID runId, String reason) {
        runRepository.findById(runId).ifPresent(run -> {
            run.markFailed(reason, clockProvider.now());
            runRepository.saveAndFlush(run);
        });
    }
}
