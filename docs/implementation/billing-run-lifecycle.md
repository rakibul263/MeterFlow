# Billing Run Lifecycle & Eligibility (Phase 7)

## 1. Billing Run States (`BillingRunStatus`)

| Status | Meaning | Transition Trigger |
|---|---|---|
| `CREATED` | Run persisted idempotently with bounded parameters & `cutoffTimestamp` | `POST /api/v1/billing-runs` (`BillingRunPersistenceHelper`) |
| `RUNNING` | Spring Batch `PrepareBillingRunTasklet` marked run active & staged eligible items | Step 1 or `/retry` reset |
| `COMPLETED` | All eligible subscription periods succeeded (`failedCount == 0`) | `BillingRunCompletionTasklet` |
| `PARTIAL_FAILURE` | Batch finished with isolated per-customer failures (`failedCount > 0`) | `BillingRunCompletionTasklet` |
| `FAILED` | Unrecoverable job-level infrastructure failure | Catch block in `BillingRunService` / Batch `FAILED` |
| `STOPPED` | Job paused/stopped mid-flight before completion | External Spring Batch stop or crash |

---

## 2. Subscription Period Eligibility & Boundary Truncation

[SubscriptionManagementService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/application/SubscriptionManagementService.java) exports `SubscriptionQueryApi.findBillablePeriods(...)` returning immutable [BillableSubscriptionPeriod.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/api/BillableSubscriptionPeriod.java) projections:

1. **Completed / Closed Windows**: Includes non-trial periods (`trial = false`) whose `periodEnd <= cutoffTimestamp` OR `status = CLOSED_IN_GRACE` with `closedAt <= cutoffTimestamp`.
2. **State Filtering**: Excludes `PENDING`, `TRIALING`, `EXPIRED`, `CANCELLED` periods starting after `cancelledAt`, and `PAUSED` periods starting after `pausedAt`.
3. **Half-Open Windows (`[periodStart, effectivePeriodEnd)`)**: Preserves Phase 6 calendar anchor boundaries across short months and leap years; if immediately cancelled before nominal `periodEnd`, `effectivePeriodEnd()` truncates strictly to `cancelledAt` (`> periodStart`) so post-cancellation periods are never billed.
4. **Duplicate Prevention**: Before billing any period item, [SubscriptionPeriodBillingCoordinator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/SubscriptionPeriodBillingCoordinator.java) checks `invoiceRepository.findActiveForPeriod(subscriptionId, periodId)`: `FINALIZED` periods immediately return as idempotent no-ops, while existing `DRAFT` periods recalculate safely in place.
