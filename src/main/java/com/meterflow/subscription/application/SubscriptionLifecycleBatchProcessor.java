package com.meterflow.subscription.application;

import com.meterflow.shared.api.ClockProvider;
import com.meterflow.subscription.api.SubscriptionLifecycleBatchResult;
import com.meterflow.subscription.api.SubscriptionStatus;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionJpaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Bounded, multi-instance safe (per-item REQUIRES_NEW + FOR UPDATE SKIP LOCKED)
 * background lifecycle processor handling due trials, end-of-period changes, cancellations, and renewals.
 */
@Service
public class SubscriptionLifecycleBatchProcessor {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionLifecycleBatchProcessor.class);

    private final SubscriptionJpaRepository subscriptionRepository;
    private final SingleSubscriptionLifecycleExecutor singleExecutor;
    private final MeterFlowSubscriptionProperties properties;
    private final ClockProvider clockProvider;
    private final SubscriptionMetrics metrics;

    public SubscriptionLifecycleBatchProcessor(
            SubscriptionJpaRepository subscriptionRepository,
            SingleSubscriptionLifecycleExecutor singleExecutor,
            MeterFlowSubscriptionProperties properties,
            ClockProvider clockProvider,
            SubscriptionMetrics metrics
    ) {
        this.subscriptionRepository = subscriptionRepository;
        this.singleExecutor = singleExecutor;
        this.properties = properties;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
    }

    public SubscriptionLifecycleBatchResult processDueBatch() {
        Instant now = clockProvider.now();
        int batchSize = properties.schedulerBatchSize();

        int trialsConverted = 0;
        int trialsExpired = 0;
        int periodsRenewed = 0;
        int scheduledChangesApplied = 0;
        int scheduledCancellations = 0;
        int failures = 0;

        List<UUID> dueTrialIds = subscriptionRepository.findDueTrialIds(now, batchSize);
        for (UUID trialSubId : dueTrialIds) {
            try {
                SubscriptionStatus outcome = singleExecutor.processSingleTrial(trialSubId, now);
                if (outcome == SubscriptionStatus.ACTIVE) {
                    trialsConverted++;
                } else if (outcome == SubscriptionStatus.EXPIRED) {
                    trialsExpired++;
                }
            } catch (Exception ex) {
                failures++;
                metrics.recordScheduledFailure();
                log.warn("Failed processing due trial subscriptionId={}: {}", trialSubId, ex.getMessage());
            }
        }

        List<UUID> dueActiveIds = subscriptionRepository.findDueActivePeriodIds(now, batchSize);
        for (UUID activeSubId : dueActiveIds) {
            try {
                var outcome = singleExecutor.processSingleActivePeriodEnd(activeSubId, now);
                if (outcome != null) {
                    if (outcome.renewed()) {
                        periodsRenewed++;
                    }
                    if (outcome.cancelled()) {
                        scheduledCancellations++;
                    }
                    if (outcome.changeApplied()) {
                        scheduledChangesApplied++;
                    }
                }
            } catch (Exception ex) {
                failures++;
                metrics.recordScheduledFailure();
                log.warn("Failed processing due period end subscriptionId={}: {}", activeSubId, ex.getMessage());
            }
        }

        metrics.setActiveSubscriptionsCount(subscriptionRepository.countByStatus(SubscriptionStatus.ACTIVE));

        if ((trialsConverted + trialsExpired + periodsRenewed + scheduledCancellations + failures) > 0) {
            log.info(
                    "Subscription lifecycle pass trialsConverted={} trialsExpired={} periodsRenewed={} changesApplied={} cancellations={} failures={}",
                    trialsConverted, trialsExpired, periodsRenewed, scheduledChangesApplied, scheduledCancellations, failures
            );
        }

        return new SubscriptionLifecycleBatchResult(
                trialsConverted,
                trialsExpired,
                periodsRenewed,
                scheduledChangesApplied,
                scheduledCancellations,
                failures
        );
    }
}

@Configuration
@EnableScheduling
@ConditionalOnProperty(
        name = "meterflow.subscription.scheduler-enabled",
        havingValue = "true",
        matchIfMissing = true
)
class SubscriptionLifecycleScheduler {

    private final SubscriptionLifecycleBatchProcessor batchProcessor;

    SubscriptionLifecycleScheduler(SubscriptionLifecycleBatchProcessor batchProcessor) {
        this.batchProcessor = batchProcessor;
    }

    @Scheduled(fixedDelayString = "${meterflow.subscription.scheduler-fixed-delay-ms:5000}")
    public void runLifecyclePass() {
        batchProcessor.processDueBatch();
    }
}
