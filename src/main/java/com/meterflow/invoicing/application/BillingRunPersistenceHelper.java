package com.meterflow.invoicing.application;

import com.meterflow.invoicing.api.BillingRunItemStatus;
import com.meterflow.invoicing.api.BillingRunResponse;
import com.meterflow.invoicing.api.BillingRunStatus;
import com.meterflow.invoicing.api.CreateBillingRunRequest;
import com.meterflow.invoicing.domain.InvoicingErrorCode;
import com.meterflow.invoicing.domain.InvoicingException;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunEntity;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemEntity;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunJpaRepository;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CommandIdempotencyApi;
import com.meterflow.shared.api.UuidV7Generator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Transactional persistence coordinator keeping billing run creation, idempotency snapshots,
 * retry state reset, and failure marking isolated outside non-transactional {@code JobOperator} launches.
 */
@Service
public class BillingRunPersistenceHelper {

    private final BillingRunJpaRepository billingRunRepository;
    private final BillingRunItemJpaRepository itemRepository;
    private final CommandIdempotencyApi commandIdempotencyApi;
    private final AuditRecorder auditRecorder;
    private final ClockProvider clockProvider;
    private final BillingMetrics metrics;
    private final MeterFlowBillingProperties properties;

    public BillingRunPersistenceHelper(
            BillingRunJpaRepository billingRunRepository,
            BillingRunItemJpaRepository itemRepository,
            CommandIdempotencyApi commandIdempotencyApi,
            AuditRecorder auditRecorder,
            ClockProvider clockProvider,
            BillingMetrics metrics,
            MeterFlowBillingProperties properties
    ) {
        this.billingRunRepository = billingRunRepository;
        this.itemRepository = itemRepository;
        this.commandIdempotencyApi = commandIdempotencyApi;
        this.auditRecorder = auditRecorder;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
        this.properties = properties;
    }

    @Transactional
    public StagedRun createStagedRunIdempotently(
            InvoicingOrganizationContextResolver.AuthorizedTenant tenant,
            String idempotencyKey,
            CreateBillingRunRequest request,
            String clientIp
    ) {
        if (request.billingPeriodStart() != null && request.billingPeriodEnd() != null
                && !request.billingPeriodEnd().isAfter(request.billingPeriodStart())) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                    "billingPeriodEnd must be strictly after billingPeriodStart."
            );
        }

        var exec = commandIdempotencyApi.execute(
                "BILLING_RUN_CREATE",
                tenant.organizationId(),
                idempotencyKey,
                request != null ? request : Map.of(),
                201,
                BillingRunResponse.class,
                properties.idempotencyTtl(),
                () -> {
                    Instant now = clockProvider.now();
                    Instant cutoff = request != null && request.cutoffTimestamp() != null
                            ? request.cutoffTimestamp()
                            : now;
                    BillingRunEntity entity = new BillingRunEntity(
                            UuidV7Generator.next(),
                            tenant.organizationId(),
                            request != null ? request.billingPeriodStart() : null,
                            request != null ? request.billingPeriodEnd() : null,
                            cutoff,
                            request != null ? request.customerId() : null,
                            request != null ? request.subscriptionId() : null,
                            request != null && request.isAutoFinalize(),
                            sanitizeKey(idempotencyKey),
                            tenant.actorEmail(),
                            now
                    );
                    billingRunRepository.saveAndFlush(entity);
                    metrics.recordRunStarted();

                    auditRecorder.record(new AuditEventCommand(
                            tenant.actorUserId(),
                            tenant.actorRole(),
                            tenant.organizationId(),
                            "BILLING_RUN_CREATED",
                            "BILLING_RUN",
                            entity.getId(),
                            Map.of("autoFinalize", entity.isAutoFinalize(), "cutoffTimestamp", cutoff.toString()),
                            clientIp
                    ));
                    return InvoicingMapper.toBillingRunResponse(entity);
                }
        );
        return new StagedRun(exec.response(), exec.replayed());
    }

    @Transactional
    public BillingRunEntity prepareRetryOrRestart(UUID organizationId, UUID billingRunId) {
        BillingRunEntity run = billingRunRepository.findByIdAndOrganizationId(billingRunId, organizationId)
                .orElseThrow(() -> new InvoicingException(
                        InvoicingErrorCode.BILLING_RUN_NOT_FOUND,
                        "Billing run not found."
                ));
        if (run.getStatus() == BillingRunStatus.COMPLETED) {
            throw new InvoicingException(
                    InvoicingErrorCode.BILLING_RUN_INVALID_STATE,
                    "Completed billing run with zero failures cannot be retried."
            );
        }
        Instant now = clockProvider.now();
        List<BillingRunItemEntity> failedItems = itemRepository.findByBillingRunIdAndStatusInOrderByIdAsc(
                billingRunId, List.of(BillingRunItemStatus.FAILED));
        for (BillingRunItemEntity failed : failedItems) {
            failed.resetForRetry(now);
        }
        if (!failedItems.isEmpty()) {
            itemRepository.saveAll(failedItems);
        }
        run.markRunning(run.getSpringBatchJobExecutionId(), now);
        billingRunRepository.save(run);
        metrics.recordBatchRetry();
        return run;
    }

    @Transactional
    public void attachJobExecutionId(UUID billingRunId, Long jobExecutionId) {
        billingRunRepository.findById(billingRunId).ifPresent(run -> {
            run.attachBatchExecutionId(jobExecutionId, clockProvider.now());
            billingRunRepository.save(run);
        });
    }

    @Transactional
    public void markRunFailed(UUID billingRunId, String errorSummary) {
        billingRunRepository.findById(billingRunId).ifPresent(run -> {
            int total = itemRepository.countByBillingRunId(billingRunId);
            int succeeded = itemRepository.countByBillingRunIdAndStatus(billingRunId, BillingRunItemStatus.SUCCEEDED);
            int failed = itemRepository.countByBillingRunIdAndStatus(billingRunId, BillingRunItemStatus.FAILED);
            run.recordCompletion(
                    BillingRunStatus.FAILED,
                    total,
                    succeeded,
                    failed,
                    0,
                    0,
                    errorSummary != null && errorSummary.length() > 500 ? errorSummary.substring(0, 500) : errorSummary,
                    clockProvider.now()
            );
            billingRunRepository.save(run);
        });
        metrics.recordRunFailed();
    }

    private String sanitizeKey(String idempotencyKey) {
        return (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey.trim();
    }

    public record StagedRun(BillingRunResponse response, boolean replayed) {
    }
}
