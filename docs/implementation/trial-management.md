# Trial Management Architecture (Phase 6)

## 1. Trial Configuration & Precedence Rules

MeterFlow supports configurable trial policies both per plan version (`trial_configurations`) and per subscription override (`CreateSubscriptionRequest.trialConfig` or `POST /api/v1/subscriptions/{id}/start-trial`):

| Setting | Source & Precedence | Validation & Behavior |
|---|---|---|
| `trialDays` | Inline [TrialConfigRequest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/api/TrialConfigRequest.java) overrides registered [TrialConfigurationEntity.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/infrastructure/persistence/TrialConfigurationEntity.java) | Must satisfy `trialDays >= 1`; rejects with `422 INVALID_TRIAL_CONFIGURATION` if neither source is configured |
| `autoConvertToPaid` | Defaults to `true` when omitted | Determines whether due trial completion transitions to `ACTIVE` (`true`) or `EXPIRED` (`false`) |
| `usageIncludedDuringTrial` | Defaults to `true` when omitted | Controls `subscriptions.usage_eligible` during `TRIALING` so downstream metering/pricing knows whether trial usage is billable |

Plan-level defaults are managed idempotently via `PUT /api/v1/subscriptions/trial-configurations` using `CreateTrialConfigurationRequest`, validating that the referenced `pricingPlanVersionId` is `PUBLISHED` and belongs to an `ACTIVE` plan.

---

## 2. Deterministic Trial Window & Conversion Pipeline

```mermaid
sequenceDiagram
    participant API as Client / Scheduler
    participant SVC as SubscriptionManagementService
    participant CAT as PlanCatalogueQueryApi
    participant DB as PostgreSQL

    API->>SVC: Provision / Start Trial
    SVC->>SVC: trialEnd = trialStart + trialDays (UTC)
    SVC->>DB: Save sub (status=TRIALING) + trial period [trialStart, trialEnd)
    Note over SVC,DB: Batch worker claims due trials with FOR UPDATE SKIP LOCKED
    API->>SVC: processDueTrial(lockedSub, now)
    SVC->>CAT: Check plan ARCHIVED & version status == PUBLISHED
    SVC->>DB: Close trial period (CLOSED_IN_GRACE) + emit SubscriptionPeriodClosedEvent
    alt autoConvert == true AND plan ACTIVE/PUBLISHED
        SVC->>SVC: anchor = trialEnd; compute paid period [trialEnd, trialEnd + cycle)
        SVC->>DB: Update status=ACTIVE, usageEligible=true + open paid period
        SVC->>API: Emit TrialConvertedEvent
    else autoConvert == false OR plan/version ineligible
        SVC->>DB: Update status=EXPIRED, usageEligible=false
        SVC->>API: Emit TrialExpiredEvent
    end
```

### Idempotency & Fault Safety
- **Row-Level Claiming**: [SubscriptionJpaRepository.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/infrastructure/persistence/SubscriptionJpaRepository.java) selects due trials with `WHERE status = 'TRIALING' AND trial_end <= :now` and acquires rows individually via `claimDueTrialById` (`FOR UPDATE SKIP LOCKED`).
- **One-Time Transition Guarantee**: Re-running the scheduler after a trial has transitioned (`TRIALING -> ACTIVE` or `TRIALING -> EXPIRED`) matches zero rows and produces zero duplicate periods or duplicate events.
- **Anchor Reset on Conversion**: When a trial converts at `trialEnd`, the first paid `BillingCycleAnchor` resets cleanly to `trialEnd` (`BillingCycleAnchor.fromInstant(anchorInstant)`), while `nextPeriodAfter` ensures later renewals align with the paid anchor rather than drifting by trial index count.
