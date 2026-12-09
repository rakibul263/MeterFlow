# Threshold Alert Lifecycle & Notification Integration (Phase 9)

## 1. Ascending Multi-Crossing & Durable Deduplication ([BudgetThresholdEvaluationService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/application/BudgetThresholdEvaluationService.java))

1. Computes `consumptionPercentage = (consumedAmount * 100) / budgetAmount` (`DECIMAL128` -> `HALF_EVEN` scale `4`).
2. Determines `billingPeriodKey`:
   - `BILLING_PERIOD` budgets: `"SUB:" + subscriptionPeriodId` (automatically resets when subscription enters a new `SubscriptionPeriodEntity`).
   - `MONTHLY` budgets: `"CAL:" + YYYY-MM` in UTC.
3. Identifies all configured thresholds `>= thresholdPercent` not yet recorded for `(budgetId, billingPeriodKey)` sorted strictly **ascending** (e.g., jumping straight from `0% -> 105%` processes `50`, then `80`, then `100`).
4. Claims each threshold atomically via [JdbcBudgetAlertStore.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/infrastructure/persistence/JdbcBudgetAlertStore.java):
   - Executes PostgreSQL `INSERT INTO budget_threshold_alerts (...) ON CONFLICT (budget_id, billing_period_key, threshold_percent) DO NOTHING RETURNING id` (`uq_bta_dedup`).
   - Eliminates race duplicates and Hibernate transaction poisoning across concurrent evaluators or Redis restarts.
   - If consumption drops due to negative proration adjustments and later climbs again, prior threshold rows remain in `budget_threshold_alerts` and do not re-fire in the same period.

```mermaid
flowchart LR
    EVAL["Threshold Evaluation (Sorted ASC)"] --> INS["PG INSERT ON CONFLICT DO NOTHING RETURNING id"]
    INS -->|Won race| OUT["OutboxWriter -> outbox_events (usage.threshold_reached)"]
    OUT --> EVT["Publish BudgetThresholdReachedEvent"]
    EVT --> NOTIF["Notification @ApplicationModuleListener -> notifications (IN_APP)"]
    INS -->|Conflict ignored| SKIP["0 Duplicate Events / Alerts"]
```

---

## 2. Notification Module Integration ([NotificationService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/notification/application/NotificationService.java))

- [BudgetThresholdNotificationListener.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/notification/application/BudgetThresholdNotificationListener.java) listens via Spring Modulith `@ApplicationModuleListener` to `BudgetThresholdReachedEvent`.
- [JdbcNotificationInsertHelper.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/notification/infrastructure/persistence/JdbcNotificationInsertHelper.java) persists `IN_APP` alerts (`status = UNREAD`) with `ON CONFLICT (organization_id, source_event_id, channel) DO NOTHING` (`uq_notif_org_src_channel`), making Spring Modulith event retries 100% idempotent.
- Outbox entries (`aggregate_type = 'BUDGET_ALERT'`, `event_type = 'usage.threshold_reached'`) remain queued safely in `outbox_events` for Phase 11 webhook dispatch; no external email/SMS or HTTP webhooks execute in Phase 9.
