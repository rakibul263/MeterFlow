package com.meterflow.livespend.application;

import com.meterflow.livespend.infrastructure.persistence.SpendEstimateJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.subscription.api.SubscriptionPeriodResponse;
import com.meterflow.subscription.api.SubscriptionQueryApi;
import com.meterflow.subscription.api.SubscriptionResponse;
import com.meterflow.subscription.api.SubscriptionStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Bounded, multi-instance safe background refresh worker updating stale/dirty live spend snapshots
 * and warming newly provisioned subscriptions without loading all customers into memory.
 */
@Service
public class LiveSpendRefreshWorker {

    private static final Logger log = LoggerFactory.getLogger(LiveSpendRefreshWorker.class);
    private static final Set<SubscriptionStatus> ACTIVE_STATUSES = Set.of(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.TRIALING,
            SubscriptionStatus.PAST_DUE
    );

    private final SpendEstimateJpaRepository estimateRepository;
    private final SubscriptionQueryApi subscriptionQueryApi;
    private final LiveSpendCalculationExecutor calculationExecutor;
    private final MeterFlowLiveSpendProperties properties;
    private final ClockProvider clockProvider;
    private final LiveSpendMetrics metrics;

    public LiveSpendRefreshWorker(
            SpendEstimateJpaRepository estimateRepository,
            SubscriptionQueryApi subscriptionQueryApi,
            LiveSpendCalculationExecutor calculationExecutor,
            MeterFlowLiveSpendProperties properties,
            ClockProvider clockProvider,
            LiveSpendMetrics metrics
    ) {
        this.estimateRepository = estimateRepository;
        this.subscriptionQueryApi = subscriptionQueryApi;
        this.calculationExecutor = calculationExecutor;
        this.properties = properties;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
    }

    public RefreshBatchResult processRefreshBatch() {
        Instant now = clockProvider.now();
        Instant staleCutoff = now.minus(properties.maxStaleAge());
        int batchSize = properties.refreshBatchSize();

        int refreshed = 0;
        int initialized = 0;
        int failures = 0;

        List<UUID> dueIds = estimateRepository.findDueEstimateIds(staleCutoff, batchSize);
        for (UUID estimateId : dueIds) {
            try {
                if (calculationExecutor.refreshSingleByEstimateId(estimateId)) {
                    refreshed++;
                }
            } catch (Exception ex) {
                failures++;
                metrics.recordRefreshFailure();
                log.warn("Background live spend refresh failed estimateId={}: {}", estimateId, ex.getMessage());
            }
        }

        int remainingCapacity = Math.max(0, batchSize - dueIds.size());
        if (remainingCapacity > 0) {
            List<SubscriptionResponse> activeSubs = subscriptionQueryApi.findSubscriptionsByStatuses(
                    ACTIVE_STATUSES, 0, remainingCapacity);
            for (SubscriptionResponse sub : activeSubs) {
                try {
                    Optional<SubscriptionPeriodResponse> openPeriod = subscriptionQueryApi
                            .findOpenPeriod(sub.organizationId(), sub.id());
                    if (openPeriod.isEmpty()) {
                        continue;
                    }
                    SubscriptionPeriodResponse period = openPeriod.get();
                    if (estimateRepository.findByOrganizationIdAndSubscriptionIdAndSubscriptionPeriodId(
                            sub.organizationId(), sub.id(), period.id()).isEmpty()) {
                        calculationExecutor.computeAndPersist(sub, period);
                        initialized++;
                    }
                } catch (Exception ex) {
                    failures++;
                    metrics.recordRefreshFailure();
                    log.warn("Failed warming initial live spend for subId={}: {}", sub.id(), ex.getMessage());
                }
            }
        }

        if ((refreshed + initialized + failures) > 0) {
            log.debug("Live spend refresh pass refreshed={} initialized={} failures={}",
                    refreshed, initialized, failures);
        }
        return new RefreshBatchResult(refreshed, initialized, failures);
    }

    public record RefreshBatchResult(int refreshed, int initialized, int failures) {
    }
}

@Configuration
@EnableScheduling
@ConditionalOnProperty(
        name = "meterflow.livespend.refresh-scheduler-enabled",
        havingValue = "true",
        matchIfMissing = true
)
class LiveSpendRefreshScheduler {

    private final LiveSpendRefreshWorker worker;

    LiveSpendRefreshScheduler(LiveSpendRefreshWorker worker) {
        this.worker = worker;
    }

    @Scheduled(fixedDelayString = "${meterflow.livespend.refresh-fixed-delay-ms:5000}")
    public void runPeriodicRefresh() {
        worker.processRefreshBatch();
    }
}
