# Subscription Background Scheduling & Concurrency Safety (Phase 6)

## 1. Configuration & Activation

Scheduled execution is governed by [MeterFlowSubscriptionProperties.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/application/MeterFlowSubscriptionProperties.java) under `meterflow.subscription.*`:

| Property | Default (`application.yml`) | Test Profile (`application-test.yml`) | Purpose |
|---|---|---|---|
| `scheduler-enabled` | `true` | `false` | Enables/disables `@Scheduled` background cron while keeping explicit `SubscriptionLifecycleBatchProcessor.processDueBatch()` callable in tests |
| `scheduler-fixed-delay-ms` | `60000` | `60000` | Fixed delay between lifecycle sweeps |
| `scheduler-batch-size` | `100` | `100` | Bounded ID batch size (`1..500`) preventing unbounded heap locks |
| `allow-immediate-downgrades` | `true` | `true` | Toggle controlling immediate vs EOP-only downgrades |
| `idempotency-ttl` | `30d` | `30d` | Retention TTL for `idempotency_records` |

---

## 2. Multi-Instance Concurrency & Failure Isolation Architecture

```mermaid
flowchart TB
    SCHED["SubscriptionLifecycleScheduler (@Scheduled)"]
    PROC["SubscriptionLifecycleBatchProcessor.processDueBatch()"]
    TRIALS["findDueTrialIds(now, batchSize)"]
    ACTIVES["findDueActivePeriodIds(now, batchSize)"]
    EXEC["SingleSubscriptionLifecycleExecutor (REQUIRES_NEW)"]
    CLAIM_T["claimDueTrialById -> FOR UPDATE SKIP LOCKED"]
    CLAIM_A["claimDueActiveById -> FOR UPDATE SKIP LOCKED"]
    SVC["SubscriptionManagementService"]
    MET["SubscriptionMetrics & failures counter"]

    SCHED --> PROC
    PROC --> TRIALS --> EXEC --> CLAIM_T --> SVC
    PROC --> ACTIVES --> EXEC --> CLAIM_A --> SVC
    EXEC -. "Exception caught per item" .-> MET
```

### Key Reliability Properties
- **Multi-Instance Safety (`FOR UPDATE SKIP LOCKED`)**: Candidate ID queries ([SubscriptionJpaRepository.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/infrastructure/persistence/SubscriptionJpaRepository.java)) fetch bounded IDs (`idx_sub_due_trials`, `idx_sub_due_renewals`), while [SingleSubscriptionLifecycleExecutor.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/application/SingleSubscriptionLifecycleExecutor.java) re-checks status/timestamp under `FOR UPDATE SKIP LOCKED` in an isolated `REQUIRES_NEW` transaction. Concurrent nodes never double-convert trials, double-renew periods, or block on held locks.
- **Fault Isolation**: Exceptions on one subscription roll back only that subscription's `REQUIRES_NEW` transaction, increment `meterflow.subscription.scheduler.failures`, and allow remaining items in the batch to succeed cleanly.
- **Entity Optimistic Locking (`@Version`)**: API mutations (`subscriptions.version`, `subscription_periods.version`, `subscription_changes.version`) protect against concurrent stale updates, mapped by [GlobalExceptionHandler.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/exception/GlobalExceptionHandler.java) to `409 CONFLICT`.
- **ACID Command Idempotency**: Provisioning, changes, pause, resume, and cancel serialize retries through [JdbcCommandIdempotencyService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/infrastructure/JdbcCommandIdempotencyService.java) using `pg_advisory_xact_lock`, SHA-256 request digests (`409 IDEMPOTENCY_CONFLICT` on payload divergence), and JSONB response snapshot replay.
