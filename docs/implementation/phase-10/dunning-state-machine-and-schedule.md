# MeterFlow — Dunning State Machine and Retry Schedule

## 1. Dunning State Lifecycle

```mermaid
stateDiagram-v2
    [*] --> PAST_DUE : Initial Payment Failed (Schedule Day 1, 3, 7)
    PAST_DUE --> RETRYING : Claim Due SCHEDULED Retry (FOR UPDATE SKIP LOCKED)
    RETRYING --> PAST_DUE : Day 1 or Day 3 Failed (Wait Next Retry)
    RETRYING --> SUSPENDED : Day 7 Retry Failed (Suspend Account & Subscription)
    RETRYING --> RECOVERED : Scheduled Retry Succeeded / Credits Settled
    PAST_DUE --> RECOVERED : Manual Payment or Credit Settlement
    SUSPENDED --> RECOVERED : Full Overdue Settlement (Triggers Reactivation Check)
    PAST_DUE --> WRITTEN_OFF : Admin Write-Off
    SUSPENDED --> WRITTEN_OFF : Admin Write-Off
```

## 2. Day 1 / Day 3 / Day 7 Persistent Queue (`DunningSchedulePolicy`)

- Configurable offsets default to `[1, 3, 7]` days (`meterflow.payments.dunning.retry-offset-days`) added in UTC to `initial_failed_at`:
  - **Day 1 (`offset = 1`)**: `failedAt + 24 hours` (`DUNNING_DAY_1`)
  - **Day 3 (`offset = 3`)**: `failedAt + 72 hours` (`DUNNING_DAY_3`)
  - **Day 7 (`offset = 7`)**: `failedAt + 168 hours` (`DUNNING_DAY_7`)
- [DunningRetryScheduler.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/application/DunningRetryScheduler.java) polls periodically in production (`meterflow.payments.dunning.scheduler-enabled: true`) and runs deterministically in tests (`scheduler-enabled: false` in `application-test.yml`) driven strictly by [ClockProvider.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/api/ClockProvider.java) — zero `Thread.sleep` waits.
- Every retry recalculates live remaining `outstandingAmount` before invoking `PaymentProvider` so partial payments or credits applied mid-dunning reduce the charged retry amount.
