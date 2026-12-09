# Spring Batch 6 Partitioned Billing Architecture (Phase 7)

## 1. Configuration & Auto-Startup Prevention

MeterFlow uses `spring-boot-starter-batch` + `spring-boot-starter-batch-jdbc` (`Spring Batch 6.0.6` on `Spring Boot 4.0.10`), configured in [application.yml](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/application.yml):

- `spring.batch.job.enabled: false` (prevents unintended batch runs at application startup).
- `spring.batch.jdbc.initialize-schema: never` (Flyway [V7__init_billing_and_invoicing.sql](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/db/migration/V7__init_billing_and_invoicing.sql) owns all `BATCH_*` metadata tables and sequences).
- `spring.batch.jdbc.isolation-level-for-create: read_committed` (prevents serialization errors on concurrent partition metadata inserts in PostgreSQL).
- Typed `meterflow.billing.batch.*` ([MeterFlowBillingProperties.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/MeterFlowBillingProperties.java)): `chunkSize = 50`, `partitions = 8`, `workerThreads = 4`, `skipLimit = 1000`.

---

## 2. Job & Step Topology ([BillingBatchConfiguration.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/BillingBatchConfiguration.java))

```mermaid
flowchart LR
    LAUNCH["BillingRunService (non-TX -> JobOperator)"] --> S1["Step 1: prepareBillingRunStep (Tasklet, allowStartIfComplete=true)"]
    S1 --> S2["Step 2: partitionedBillingStep (BillingPartitioner, gridSize=8, bounded pool=4)"]
    S2 --> W0["Worker Partition 0..7 (Chunk=50, FaultTolerant skip + BillingItemSkipListener)"]
    W0 --> S3["Step 3: completeBillingRunStep (Tasklet, allowStartIfComplete=true)"]
```

### Reader / Processor / Writer / Listener Responsibilities
- **[BillingRunPreparationTasklet.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/BillingRunPreparationTasklet.java)**: Idempotently stages candidate `billing_run_items` tagged with `partitionId = floorMod(customerId.hashCode(), partitions)`.
- **[BillingPartitioner.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/BillingPartitioner.java)**: Spawns execution contexts exclusively for partition buckets holding `PENDING` items (producing 0 worker steps for empty runs).
- **[BillingPartitionItemReader.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/BillingPartitionItemReader.java)**: `@StepScope` keyset-paginated reader fetching bounded `chunkSize` scalar UUIDs (`PENDING`, `ORDER BY id ASC`) per partition without holding full customer datasets in heap.
- **[BillingWorkerProcessor.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/BillingWorkerProcessor.java)**: Delegates inside chunk transaction to [SubscriptionPeriodBillingCoordinator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/SubscriptionPeriodBillingCoordinator.java), skipping items already `SUCCEEDED`.
- **[BillingWorkerWriter.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/BillingWorkerWriter.java)**: Batch-saves `SUCCEEDED` statuses with created/finalized `invoiceId` links.
- **[BillingItemSkipListener.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/BillingItemSkipListener.java)**: Captures isolated `RuntimeException` failures on skipped items via [BillingItemStatusRecorder.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/BillingItemStatusRecorder.java) (`Propagation.REQUIRES_NEW`) so other items in the same chunk commit cleanly.
- **[BillingRunCompletionTasklet.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/BillingRunCompletionTasklet.java)**: Reconciles `succeeded_count`, `failed_count`, `draft_invoices_created`, and `finalized_invoices_created` from PostgreSQL truth.
