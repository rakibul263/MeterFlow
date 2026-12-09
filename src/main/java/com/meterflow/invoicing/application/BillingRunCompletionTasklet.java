package com.meterflow.invoicing.application;

import com.meterflow.invoicing.api.BillingRunItemStatus;
import com.meterflow.invoicing.api.BillingRunStatus;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunEntity;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Step 3 Tasklet reconciling authoritative {@code billing_run_items} and {@code invoices}
 * totals onto {@link BillingRunEntity} cleanly upon completion or restart recovery.
 */
@Component
@StepScope
public class BillingRunCompletionTasklet implements Tasklet {

    private final UUID billingRunId;
    private final BillingRunJpaRepository billingRunRepository;
    private final BillingRunItemJpaRepository itemRepository;
    private final InvoiceJpaRepository invoiceRepository;
    private final ClockProvider clockProvider;
    private final BillingMetrics metrics;

    public BillingRunCompletionTasklet(
            @Value("#{jobParameters['billingRunId']}") String billingRunIdRaw,
            BillingRunJpaRepository billingRunRepository,
            BillingRunItemJpaRepository itemRepository,
            InvoiceJpaRepository invoiceRepository,
            ClockProvider clockProvider,
            BillingMetrics metrics
    ) {
        this.billingRunId = UUID.fromString(billingRunIdRaw);
        this.billingRunRepository = billingRunRepository;
        this.itemRepository = itemRepository;
        this.invoiceRepository = invoiceRepository;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        BillingRunEntity run = billingRunRepository.findById(billingRunId)
                .orElseThrow(() -> new IllegalStateException("BillingRun not found: " + billingRunId));

        int total = itemRepository.countByBillingRunId(billingRunId);
        int succeeded = itemRepository.countByBillingRunIdAndStatus(billingRunId, BillingRunItemStatus.SUCCEEDED);
        int failed = itemRepository.countByBillingRunIdAndStatus(billingRunId, BillingRunItemStatus.FAILED);
        int drafts = invoiceRepository.countByBillingRunIdAndStatus(billingRunId, InvoiceStatus.DRAFT);
        int finalized = invoiceRepository.countByBillingRunIdAndStatus(billingRunId, InvoiceStatus.FINALIZED);

        BillingRunStatus finalStatus = failed > 0 ? BillingRunStatus.PARTIAL_FAILURE : BillingRunStatus.COMPLETED;
        String summary = failed > 0
                ? failed + " subscription period(s) failed during billing; inspect billing_run_items and retry."
                : null;

        Instant now = clockProvider.now();
        run.recordCompletion(finalStatus, total, succeeded, failed, drafts, finalized, summary, now);
        billingRunRepository.save(run);

        metrics.recordRunCompleted();
        return RepeatStatus.FINISHED;
    }
}
