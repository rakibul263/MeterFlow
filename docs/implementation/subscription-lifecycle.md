# Subscription Lifecycle & Period Boundaries (Phase 6)

## 1. Provisioning Paths (`POST /api/v1/subscriptions`)

Customer subscriptions support three deterministic initial entry states governed by [SubscriptionManagementService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/application/SubscriptionManagementService.java) and [CreateSubscriptionRequest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/api/CreateSubscriptionRequest.java):

| Entry Mode | Initial Status | `usageEligible` | Initial Period Created | Notes |
|---|---|---|---|---|
| `startPending = true` | `PENDING` | `false` | None | Activated later via `/activate` or `/start-trial` |
| `startTrial = true` | `TRIALING` | Configurable (`trialUsageIncluded`) | Trial `OPEN` period `[startAt, trialEnd)` (`is_trial = true`) | Uses inline `trialConfig` or registered `trial_configurations` |
| Standard active (default) | `ACTIVE` | `true` | Paid `OPEN` period 0 anchored on `startAt` | Usage metering & renewal tracking start immediately |

Each customer can hold at most one non-terminal subscription (`PENDING | TRIALING | ACTIVE | PAUSED | PAST_DUE | SUSPENDED`) per `(organization_id, pricing_plan_id)`, enforced at both service check and PostgreSQL partial unique index (`uq_sub_active_org_cust_plan`).

---

## 2. Calendar Anchor & Variable Month Arithmetic ([BillingPeriodCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/domain/BillingPeriodCalculator.java))

Calendar periods use explicit **UTC `YearMonth` + clamped `anchorDay` (`1..31`)** arithmetic rather than fixed 30-day (`86400 * 30`) offsets:

```mermaid
flowchart LR
    JAN["Period 0 Start: 2026-01-31T00:00:00Z (anchorDay=31)"] --> FEB["Period 0 End / Period 1 Start: 2026-02-28T00:00:00Z"]
    FEB --> MAR["Period 1 End / Period 2 Start: 2026-03-31T00:00:00Z"]
    MAR --> APR["Period 2 End: 2026-04-30T00:00:00Z"]
```

- **Monthly Clamping**: `anchorDay = 31` yields `Feb 28` (non-leap) or `Feb 29` (leap year), and snaps back to `Mar 31` rather than drifting permanently to the 28th.
- **Annual Leap-Day Handling**: `2024-02-29` `ANNUAL` produces `2025-02-28`, `2026-02-28`, `2027-02-28`, and returns to `2028-02-29` in the next leap year.
- **Trial & Pause Index Independence**: `BillingPeriodCalculator.nextPeriodAfter(anchor, billingCycle, completedPeriodEnd)` computes calendar steps relative to `(anchor.anchorTimestamp(), completedPeriodEnd)` using `ChronoUnit.MONTHS` / `ChronoUnit.YEARS`, preventing trial or pause period offsets from skipping calendar months on renewal.

---

## 3. Pause, Resume & Cancellation Semantics

- **Pause (`POST /api/v1/subscriptions/{id}/pause`)**: Transitions `ACTIVE -> PAUSED`, sets `usage_eligible = false`, records `paused_at` / `pause_reason`, clears `next_renewal_at`, and preserves `anchor_day` and `current_period_start` / `current_period_end`.
- **Resume (`POST /api/v1/subscriptions/{id}/resume`)**:
  - If resumed strictly before `current_period_end`, preserves the existing open billing window and calendar anchor while restoring `ACTIVE` and `usage_eligible = true`.
  - If resumed on or after `current_period_end`, closes the lapsed period (`CLOSED_IN_GRACE`), establishes a new anchor at `now`, opens a fresh contiguous calendar period, and transitions back to `ACTIVE`.
- **Cancellation (`POST /api/v1/subscriptions/{id}/cancel`)**:
  - **`END_OF_PERIOD`**: Sets `cancel_at_period_end = true` and `cancellation_effective_at = current_period_end`, supersedes any `PENDING` scheduled plan changes, leaves status `ACTIVE` and `usage_eligible = true` until period boundary rollover executes `CANCELLED`.
  - **`IMMEDIATE`**: Transitions immediately to `CANCELLED`, closes the active period at `now` (`CLOSED_IN_GRACE`), supersedes pending changes, and sets `usage_eligible = false`.

---

## 4. Phase 3 Late-Event Window Boundary Export

[SubscriptionPeriodBoundaryProvider.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/application/SubscriptionPeriodBoundaryProvider.java) implements Phase 3's `BillingPeriodBoundaryProvider` SPI. Whenever an active, trial, or cancelled period closes via `closeOpenPeriod`, its `period_end` and 72-hour `grace_ends_at` are immediately queryable so `LateArrivalClassifier` classifies incoming Phase 3 usage events deterministically as `ON_TIME`, `LATE_WITHIN_GRACE`, or `BEYOND_GRACE_WINDOW`.
