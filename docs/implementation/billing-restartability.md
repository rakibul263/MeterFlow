# Billing Restartability, Idempotency & Fault Isolation (Phase 7)

## 1. Crash-Safe Spring Batch Execution Strategy

Billing runs survive mid-execution failures, single-customer errors, and concurrent retries without creating duplicate invoices, duplicate invoice numbers, or double-consumed prorations:

1. **Transaction Boundary Separation**: [BillingRunService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/BillingRunService.java) runs outside any Spring transaction wrapper, persisting the initial `BillingRunEntity` via [BillingRunPersistenceHelper.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/BillingRunPersistenceHelper.java) first so Spring Batch's `JobRepository` transaction state validation executes cleanly under PostgreSQL concurrency.
2. **Idempotent Staging (`Step 1`)**: [BillingRunPreparationTasklet.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/BillingRunPreparationTasklet.java) checks `uq_billing_run_item_sub_period` and `allowStartIfComplete(true)`, ensuring restarts never duplicate staged work.
3. **Checkpoint-Driven Resume (`Step 2`)**: [BillingPartitioner.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/BillingPartitioner.java) & [BillingPartitionItemReader.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/BillingPartitionItemReader.java) read strictly `PENDING` rows per partition. Already-committed `SUCCEEDED` items from completed chunks remain untouched on restart.
4. **Two Recovery Paths (`/api/v1/billing-runs/{runId}/retry`)**:
   - **Native Batch Restart (`BatchStatus.FAILED` / `STOPPED`)**: Invokes `jobOperator.restart(existingExec)` on the exact failed `JobExecution` ID inside `BATCH_JOB_EXECUTION`.
   - **Partial-Failure Item Retry (`BillingRunStatus.PARTIAL_FAILURE`)**: Resets only `FAILED` items back to `PENDING` (leaving all `SUCCEEDED` invoices intact) and increments the `attempt` `JobParameter`.

---

## 2. Database-Level Duplicate & Proration Safety Nets

| Hazard | Enforcement Mechanism |
|---|---|
| Duplicate `POST /billing-runs` or `/finalize` retries | `CommandIdempotencyApi` (`idempotency_records`, advisory lock + SHA-256 hash) + `uq_billing_run_idem` |
| Duplicate invoice for the same `(subscription_id, subscription_period_id)` | Coordinator short-circuit on `FINALIZED` + PostgreSQL partial unique index `uq_invoice_active_sub_period` |
| Double proration consumption across runs/restarts | Primary key `proration_adjustment_id` in `invoice_proration_consumptions` |
| Duplicate invoice numbers under parallel workers | Atomic `INSERT ... ON CONFLICT DO UPDATE ... RETURNING` in `invoice_sequences` + `uq_invoice_org_number` |
| Single bad subscription failing healthy batch peers | `FaultTolerant` chunk scan + `BillingItemSkipListener` + `REQUIRES_NEW` failure persistence in `BillingItemStatusRecorder` |
