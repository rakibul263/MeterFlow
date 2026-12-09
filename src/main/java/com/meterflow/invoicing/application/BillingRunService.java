package com.meterflow.invoicing.application;

import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.invoicing.api.BillingRunItemResponse;
import com.meterflow.invoicing.api.BillingRunItemStatus;
import com.meterflow.invoicing.api.BillingRunResponse;
import com.meterflow.invoicing.api.BillingRunStatus;
import com.meterflow.invoicing.api.CreateBillingRunRequest;
import com.meterflow.invoicing.domain.InvoicingErrorCode;
import com.meterflow.invoicing.domain.InvoicingException;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunEntity;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunJpaRepository;
import com.meterflow.shared.api.PagedResponse;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Non-transactional Spring Batch job launch orchestrator + read API for billing runs and items.
 * Launches Spring Batch outside an enclosing Spring TX so {@link JobRepository} transaction state
 * validation succeeds cleanly under PostgreSQL concurrency.
 */
@Service
public class BillingRunService {

    private final BillingRunJpaRepository billingRunRepository;
    private final BillingRunItemJpaRepository itemRepository;
    private final BillingRunPersistenceHelper persistenceHelper;
    private final InvoicingOrganizationContextResolver organizationContextResolver;
    private final BillingMetrics metrics;
    private final ObjectProvider<JobOperator> jobOperatorProvider;
    private final ObjectProvider<JobRepository> jobRepositoryProvider;
    private final ObjectProvider<Job> billingRunJobProvider;

    public BillingRunService(
            BillingRunJpaRepository billingRunRepository,
            BillingRunItemJpaRepository itemRepository,
            BillingRunPersistenceHelper persistenceHelper,
            InvoicingOrganizationContextResolver organizationContextResolver,
            BillingMetrics metrics,
            ObjectProvider<JobOperator> jobOperatorProvider,
            ObjectProvider<JobRepository> jobRepositoryProvider,
            @Qualifier("billingRunJob") ObjectProvider<Job> billingRunJobProvider
    ) {
        this.billingRunRepository = billingRunRepository;
        this.itemRepository = itemRepository;
        this.persistenceHelper = persistenceHelper;
        this.organizationContextResolver = organizationContextResolver;
        this.metrics = metrics;
        this.jobOperatorProvider = jobOperatorProvider;
        this.jobRepositoryProvider = jobRepositoryProvider;
        this.billingRunJobProvider = billingRunJobProvider;
    }

    public BillingRunResponse triggerBillingRun(
            String organizationHeader,
            String idempotencyKey,
            CreateBillingRunRequest request,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        var staged = persistenceHelper.createStagedRunIdempotently(tenant, idempotencyKey, request, clientIp);
        if (staged.replayed()) {
            return billingRunRepository.findByIdAndOrganizationId(staged.response().id(), tenant.organizationId())
                    .map(InvoicingMapper::toBillingRunResponse)
                    .orElse(staged.response());
        }

        UUID runId = staged.response().id();
        var sample = metrics.startSample();
        try {
            JobParameters params = new JobParametersBuilder()
                    .addString("billingRunId", runId.toString(), true)
                    .addLong("attempt", 1L, true)
                    .addString("autoFinalize", String.valueOf(staged.response().autoFinalize()), false)
                    .addString("actorUserId", tenant.actorUserId().toString(), false)
                    .addString("actorIdentity", tenant.actorEmail(), false)
                    .toJobParameters();

            JobOperator jobOperator = jobOperatorProvider.getObject();
            Job billingRunJob = billingRunJobProvider.getObject();
            JobExecution exec = jobOperator.start(billingRunJob, params);
            persistenceHelper.attachJobExecutionId(runId, exec.getId());
            if (exec.getStatus().isUnsuccessful()) {
                persistenceHelper.markRunFailed(runId, "Batch job exited with status " + exec.getStatus());
            }
        } catch (Exception ex) {
            persistenceHelper.markRunFailed(runId, ex.getMessage());
            throw new InvoicingException(
                    InvoicingErrorCode.BILLING_RUN_CONFLICT,
                    "Failed executing billing run " + runId + ": " + ex.getMessage(),
                    ex
            );
        } finally {
            metrics.stopRunTimer(sample);
        }

        return billingRunRepository.findByIdAndOrganizationId(runId, tenant.organizationId())
                .map(InvoicingMapper::toBillingRunResponse)
                .orElse(staged.response());
    }

    public BillingRunResponse retryOrRestartBillingRun(String organizationHeader, UUID billingRunId, String clientIp) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        BillingRunEntity run = persistenceHelper.prepareRetryOrRestart(tenant.organizationId(), billingRunId);
        var sample = metrics.startSample();
        try {
            JobOperator jobOperator = jobOperatorProvider.getObject();
            JobRepository jobRepository = jobRepositoryProvider.getObject();
            Job billingRunJob = billingRunJobProvider.getObject();
            JobExecution restartedExec;
            Long existingExecId = run.getSpringBatchJobExecutionId();
            JobExecution existingExec = existingExecId != null ? jobRepository.getJobExecution(existingExecId) : null;

            if (existingExec != null && (existingExec.getStatus() == BatchStatus.FAILED
                    || existingExec.getStatus() == BatchStatus.STOPPED)) {
                restartedExec = jobOperator.restart(existingExec);
            } else {
                long nextAttempt = existingExec != null
                        ? Math.max(2L, getAttemptParam(existingExec) + 1L)
                        : 1L;
                JobParameters params = new JobParametersBuilder()
                        .addString("billingRunId", billingRunId.toString(), true)
                        .addLong("attempt", nextAttempt, true)
                        .addString("autoFinalize", String.valueOf(run.isAutoFinalize()), false)
                        .addString("actorUserId", tenant.actorUserId().toString(), false)
                        .addString("actorIdentity", tenant.actorEmail(), false)
                        .toJobParameters();
                restartedExec = jobOperator.start(billingRunJob, params);
            }

            persistenceHelper.attachJobExecutionId(billingRunId, restartedExec.getId());
            if (restartedExec.getStatus().isUnsuccessful()) {
                persistenceHelper.markRunFailed(billingRunId, "Batch restart exited with " + restartedExec.getStatus());
            }
        } catch (Exception ex) {
            persistenceHelper.markRunFailed(billingRunId, ex.getMessage());
            throw new InvoicingException(
                    InvoicingErrorCode.BILLING_RUN_CONFLICT,
                    "Failed restarting/retrying billing run " + billingRunId + ": " + ex.getMessage(),
                    ex
            );
        } finally {
            metrics.stopRunTimer(sample);
        }

        return billingRunRepository.findByIdAndOrganizationId(billingRunId, tenant.organizationId())
                .map(InvoicingMapper::toBillingRunResponse)
                .orElseThrow(() -> new InvoicingException(
                        InvoicingErrorCode.BILLING_RUN_NOT_FOUND,
                        "Billing run not found."
                ));
    }

    @Transactional(readOnly = true)
    public PagedResponse<BillingRunResponse> listBillingRuns(
            String organizationHeader,
            BillingRunStatus status,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<BillingRunEntity> rows = status == null
                ? billingRunRepository.findByOrganizationIdOrderByCreatedAtDescIdDesc(tenant.organizationId(), pageable)
                : billingRunRepository.findByOrganizationIdAndStatusOrderByCreatedAtDescIdDesc(
                        tenant.organizationId(), status, pageable);
        return PagedResponse.from(rows.map(InvoicingMapper::toBillingRunResponse));
    }

    @Transactional(readOnly = true)
    public BillingRunResponse getBillingRun(String organizationHeader, UUID billingRunId) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        return billingRunRepository.findByIdAndOrganizationId(billingRunId, tenant.organizationId())
                .map(InvoicingMapper::toBillingRunResponse)
                .orElseThrow(() -> new InvoicingException(
                        InvoicingErrorCode.BILLING_RUN_NOT_FOUND,
                        "Billing run not found."
                ));
    }

    @Transactional(readOnly = true)
    public PagedResponse<BillingRunItemResponse> listBillingRunItems(
            String organizationHeader,
            UUID billingRunId,
            BillingRunItemStatus status,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        billingRunRepository.findByIdAndOrganizationId(billingRunId, tenant.organizationId())
                .orElseThrow(() -> new InvoicingException(
                        InvoicingErrorCode.BILLING_RUN_NOT_FOUND,
                        "Billing run not found."
                ));
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<com.meterflow.invoicing.infrastructure.persistence.BillingRunItemEntity> rows = status == null
                ? itemRepository.findByBillingRunIdAndOrganizationIdOrderByPartitionIdAscIdAsc(
                        billingRunId, tenant.organizationId(), pageable)
                : itemRepository.findByBillingRunIdAndOrganizationIdAndStatusOrderByPartitionIdAscIdAsc(
                        billingRunId, tenant.organizationId(), status, pageable);
        return PagedResponse.from(rows.map(InvoicingMapper::toBillingRunItemResponse));
    }

    private long getAttemptParam(JobExecution exec) {
        Long attempt = exec.getJobParameters().getLong("attempt");
        return attempt != null ? attempt : 1L;
    }
}
