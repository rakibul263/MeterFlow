# Subscription Audit History & Failure Trail (Phase 6)

## 1. Append-Only Persistence (`subscription_history`)

Every state change, plan modification, proration computation, period renewal, and invalid transition attempt is appended immutably to `subscription_history` ([SubscriptionHistoryEntity.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/infrastructure/persistence/SubscriptionHistoryEntity.java)) via [SubscriptionHistoryRecorder.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/application/SubscriptionHistoryRecorder.java) alongside cross-cutting `AuditRecorder` entries and Micrometer metrics ([SubscriptionMetrics.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/application/SubscriptionMetrics.java)).

### Tracked Event Types ([SubscriptionHistoryEventType.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/api/SubscriptionHistoryEventType.java))

| Event Type | Trigger | Captured Transition / Details |
|---|---|---|
| `CREATED` | Initial provisioning (`ACTIVE` or `PENDING`) or `PENDING -> ACTIVE` | `fromStatus`, `toStatus`, `toPlanVersionId`, `seatCount` |
| `ACTIVATED` | Pending subscription activated via `/activate` | `PENDING -> ACTIVE`, paid period start |
| `TRIAL_STARTED` | Provisioned with trial or `PENDING -> TRIALING` via `/start-trial` | `toStatus = TRIALING`, `effectiveAt` |
| `TRIAL_CONVERTED` | Auto-conversion by lifecycle scheduler (`SCHEDULER`) | `TRIALING -> ACTIVE`, paid anchor instant |
| `TRIAL_EXPIRY_SKIPPED` | Reserved for conditional skip tracking | Optional diagnostic transition |
| `TRIAL_EXPIRED` | Trial completion without conversion (`autoConvert=false` or archived plan) | `TRIALING -> EXPIRED` |
| `PLAN_UPGRADED` | Immediate upgrade / migration | `fromPlanVersionId -> toPlanVersionId`, `changeId`, `netAdjustmentAmount` |
| `PLAN_DOWNGRADED` | Immediate downgrade | `fromPlanVersionId -> toPlanVersionId`, `changeId`, `netAdjustmentAmount` |
| `SEATS_CHANGED` | Immediate seat count update within same plan version | `fromSeatCount -> toSeatCount`, `changeId` |
| `SCHEDULED_CHANGE_CREATED` | EOP change queued (`PENDING`) | Target plan/seats, `effectiveAt = currentPeriodEnd` |
| `SCHEDULED_CHANGE_CANCELLED` | `DELETE .../changes/{changeId}` | `changeId` |
| `SCHEDULED_CHANGE_SUPERSEDED` | Newer EOP change, immediate change, or cancellation supersedes pending EOP change | Superseded `changeId` |
| `SCHEDULED_CHANGE_APPLIED` | Batch processor applies due EOP change at period rollover | `fromPlanVersionId -> toPlanVersionId`, `changeId` |
| `PRORATION_CALCULATED` | Mid-cycle immediate change computes proration | `prorationId`, `netAdjustment` |
| `PAUSED` | `ACTIVE -> PAUSED` | `reason`, `usageEligible = false` |
| `RESUMED` | `PAUSED -> ACTIVE` | `usageEligible = true` |
| `CANCELLATION_REQUESTED` | `END_OF_PERIOD` cancellation scheduled | `timing = END_OF_PERIOD`, `effectiveAt` |
| `CANCELLED` | Immediate cancellation or scheduled boundary cancellation | `fromStatus -> CANCELLED` |
| `PERIOD_RENEWED` | Scheduler opens next calendar-anchored period | `periodStart`, `periodEnd` metadata |
| `OPERATION_FAILED` | Rejected transition via `validateTransitionWithFailureHistory` or duplicate EOP cancel | **Committed in isolated `REQUIRES_NEW` transaction** preserving forensic record despite caller rollback |

---

## 2. Isolated Failure History (`Propagation.REQUIRES_NEW`)

When a caller attempts an illegal operation (for example, pausing an already `CANCELLED` or `PAUSED` subscription, or cancelling EOP twice), `SubscriptionManagementService` invokes `SubscriptionHistoryRecorder.recordFailedOperationRequiresNew(...)` prior to throwing `SubscriptionException(SubscriptionErrorCode.INVALID_STATE_TRANSITION)`. Because failure persistence runs under `Propagation.REQUIRES_NEW`, PostgreSQL commits the `OPERATION_FAILED` audit row even when Spring rolls back the outer endpoint transaction before returning HTTP `409 Conflict`.
