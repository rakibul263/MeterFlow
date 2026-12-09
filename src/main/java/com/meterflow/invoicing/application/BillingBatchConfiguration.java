package com.meterflow.invoicing.application;

import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.UUID;

/**
 * Spring Batch 6 job topology implementing ADR-005:
 * PrepareBillingRunTasklet -> PartitionedBillingStep (bounded workers & chunkSize) -> CompleteBillingRunTasklet.
 */
@Configuration
public class BillingBatchConfiguration {

    @Bean(name = "billingBatchTaskExecutor")
    public TaskExecutor billingBatchTaskExecutor(MeterFlowBillingProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        int threads = Math.max(1, properties.batch().workerThreads());
        executor.setCorePoolSize(threads);
        executor.setMaxPoolSize(threads);
        executor.setQueueCapacity(Math.max(16, properties.batch().partitions() * 4));
        executor.setThreadNamePrefix("billing-worker-");
        executor.initialize();
        return executor;
    }

    @Bean
    public Step prepareBillingRunStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            BillingRunPreparationTasklet preparationTasklet
    ) {
        return new StepBuilder("prepareBillingRunStep", jobRepository)
                .tasklet(preparationTasklet, transactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean
    public Step billingWorkerStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            BillingPartitionItemReader reader,
            BillingWorkerProcessor processor,
            BillingWorkerWriter writer,
            BillingItemSkipListener skipListener,
            MeterFlowBillingProperties properties
    ) {
        return new StepBuilder("billingWorkerStep", jobRepository)
                .<UUID, BillingWorkerProcessor.ProcessedBillingItem>chunk(Math.max(1, properties.batch().chunkSize()))
                .transactionManager(transactionManager)
                .reader(reader)
                .processor(processor)
                .writer(writer)
                .faultTolerant()
                .skipLimit(Math.max(1, properties.batch().skipLimit()))
                .skip(RuntimeException.class)
                .skipListener(skipListener)
                .build();
    }

    @Bean
    public Step partitionedBillingStep(
            JobRepository jobRepository,
            Step billingWorkerStep,
            BillingPartitioner billingPartitioner,
            @Qualifier("billingBatchTaskExecutor") TaskExecutor billingBatchTaskExecutor,
            MeterFlowBillingProperties properties
    ) {
        return new StepBuilder("partitionedBillingStep", jobRepository)
                .partitioner("billingWorkerStep", billingPartitioner)
                .step(billingWorkerStep)
                .gridSize(Math.max(1, properties.batch().partitions()))
                .taskExecutor(billingBatchTaskExecutor)
                .build();
    }

    @Bean
    public Step completeBillingRunStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            BillingRunCompletionTasklet completionTasklet
    ) {
        return new StepBuilder("completeBillingRunStep", jobRepository)
                .tasklet(completionTasklet, transactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(name = "billingRunJob")
    public Job billingRunJob(
            JobRepository jobRepository,
            Step prepareBillingRunStep,
            Step partitionedBillingStep,
            Step completeBillingRunStep
    ) {
        return new JobBuilder("billingRunJob", jobRepository)
                .start(prepareBillingRunStep)
                .next(partitionedBillingStep)
                .next(completeBillingRunStep)
                .build();
    }
}
