package com.meterflow.invoicing.application;

import com.meterflow.invoicing.infrastructure.persistence.BillingRunEntity;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemEntity;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.subscription.api.BillableSubscriptionPeriod;
import com.meterflow.subscription.api.SubscriptionQueryApi;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Step 1 Tasklet staging eligible {@link BillableSubscriptionPeriod} items into
 * {@code billing_run_items} idempotently before partitioned worker execution.
 */
@Component
@StepScope
public class BillingRunPreparationTasklet implements Tasklet {

    private final UUID billingRunId;
    private final BillingRunJpaRepository billingRunRepository;
    private final BillingRunItemJpaRepository itemRepository;
    private final SubscriptionQueryApi subscriptionQueryApi;
    private final MeterFlowBillingProperties properties;
    private final ClockProvider clockProvider;

    public BillingRunPreparationTasklet(
            @Value("#{jobParameters['billingRunId']}") String billingRunIdRaw,
            BillingRunJpaRepository billingRunRepository,
            BillingRunItemJpaRepository itemRepository,
            SubscriptionQueryApi subscriptionQueryApi,
            MeterFlowBillingProperties properties,
            ClockProvider clockProvider
    ) {
        this.billingRunId = UUID.fromString(billingRunIdRaw);
        this.billingRunRepository = billingRunRepository;
        this.itemRepository = itemRepository;
        this.subscriptionQueryApi = subscriptionQueryApi;
        this.properties = properties;
        this.clockProvider = clockProvider;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        BillingRunEntity run = billingRunRepository.findById(billingRunId)
                .orElseThrow(() -> new IllegalStateException("BillingRun not found: " + billingRunId));

        Instant now = clockProvider.now();
        Long jobExecId = chunkContext.getStepContext().getStepExecution().getJobExecutionId();
        run.markRunning(jobExecId, now);

        int existingItems = itemRepository.countByBillingRunId(billingRunId);
        if (existingItems == 0) {
            List<BillableSubscriptionPeriod> candidates = subscriptionQueryApi.findBillablePeriods(
                    run.getOrganizationId(),
                    run.getCutoffTimestamp(),
                    run.getTargetCustomerId(),
                    run.getTargetSubscriptionId()
            );

            int partitions = Math.max(1, properties.batch().partitions());
            for (BillableSubscriptionPeriod period : candidates) {
                if (run.getBillingPeriodStart() != null && period.periodStart().isBefore(run.getBillingPeriodStart())) {
                    continue;
                }
                if (run.getBillingPeriodEnd() != null && period.periodEnd().isAfter(run.getBillingPeriodEnd())) {
                    continue;
                }
                boolean alreadyStaged = itemRepository
                        .findByBillingRunIdAndSubscriptionIdAndSubscriptionPeriodId(
                                billingRunId, period.subscriptionId(), period.subscriptionPeriodId())
                        .isPresent();
                if (!alreadyStaged) {
                    int partitionId = Math.floorMod(period.customerId().hashCode(), partitions);
                    itemRepository.save(new BillingRunItemEntity(
                            UuidV7Generator.next(),
                            billingRunId,
                            run.getOrganizationId(),
                            period.customerId(),
                            period.subscriptionId(),
                            period.subscriptionPeriodId(),
                            period.pricingPlanVersionId(),
                            period.periodStart(),
                            period.effectivePeriodEnd(),
                            partitionId,
                            now
                    ));
                }
            }
        }

        int totalEligible = itemRepository.countByBillingRunId(billingRunId);
        run.updateTotalEligible(totalEligible, now);
        billingRunRepository.save(run);
        return RepeatStatus.FINISHED;
    }
}
