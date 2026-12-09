# Subscription State Machine (Phase 6)

All lifecycle transitions are validated centrally by [SubscriptionStateMachine.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/domain/SubscriptionStateMachine.java) using explicit `SubscriptionStatus` and `SubscriptionOperation` transition tables. Illegal transitions throw `SubscriptionException(SubscriptionErrorCode.INVALID_STATE_TRANSITION)` (`409 Conflict`) and trigger an isolated `REQUIRES_NEW` `OPERATION_FAILED` audit entry via [SubscriptionHistoryRecorder.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/application/SubscriptionHistoryRecorder.java).

---

## 1. State Transition Diagram

```mermaid
stateDiagram-v2
    [*] --> PENDING : Provision pending
    [*] --> TRIALING : Provision with trial
    [*] --> ACTIVE : Provision active

    PENDING --> TRIALING : START_TRIAL
    PENDING --> ACTIVE : ACTIVATE
    PENDING --> CANCELLED : CANCEL_IMMEDIATE

    TRIALING --> ACTIVE : TRIAL_CONVERSION
    TRIALING --> EXPIRED : TRIAL_EXPIRATION
    TRIALING --> CANCELLED : CANCEL_IMMEDIATE

    ACTIVE --> PAUSED : PAUSE
    ACTIVE --> ACTIVE : PLAN_CHANGE / SCHEDULE_PLAN_CHANGE / RENEW_PERIOD / CANCEL_AT_PERIOD_END
    ACTIVE --> CANCELLED : CANCEL_IMMEDIATE / EXECUTE_SCHEDULED_CANCELLATION

    PAUSED --> ACTIVE : RESUME
    PAUSED --> CANCELLED : CANCEL_IMMEDIATE

    PAST_DUE --> CANCELLED : CANCEL_IMMEDIATE
    SUSPENDED --> CANCELLED : CANCEL_IMMEDIATE

    CANCELLED --> [*]
    EXPIRED --> [*]
```

> `PAST_DUE` and `SUSPENDED` transition targets (`CANCEL_IMMEDIATE` currently) reserve explicit compatibility for Phase 10 dunning escalations without introducing future-phase billing logic in Phase 6.

---

## 2. Explicit Transition Matrix

| Current State (`SubscriptionStatus`) | Operation (`SubscriptionOperation`) | Target State | Notes |
|---|---|---|---|
| `PENDING` | `START_TRIAL` | `TRIALING` | Requires trial policy (`trialConfig` or registered config) |
| `PENDING` | `ACTIVATE` | `ACTIVE` | Opens paid period 0 anchored at activation instant |
| `PENDING` | `CANCEL_IMMEDIATE` | `CANCELLED` | Terminal |
| `TRIALING` | `TRIAL_CONVERSION` | `ACTIVE` | Closes trial period, opens paid period anchored on `trialEnd` |
| `TRIALING` | `TRIAL_EXPIRATION` | `EXPIRED` | Sets `usage_eligible = false`, terminal |
| `TRIALING` | `CANCEL_IMMEDIATE` | `CANCELLED` | Closes trial period, terminal |
| `ACTIVE` | `PAUSE` | `PAUSED` | Sets `usage_eligible = false`, preserves `anchorDay` |
| `ACTIVE` | `PLAN_CHANGE` | `ACTIVE` | Immediate upgrade/downgrade/seat update + proration |
| `ACTIVE` | `SCHEDULE_PLAN_CHANGE` | `ACTIVE` | Queues `PENDING` EOP change at `currentPeriodEnd` |
| `ACTIVE` | `RENEW_PERIOD` | `ACTIVE` | Executes due EOP change (if any) & opens next period |
| `ACTIVE` | `CANCEL_AT_PERIOD_END` | `ACTIVE` | Sets `cancelAtPeriodEnd = true`, stays usable until boundary |
| `ACTIVE` | `CANCEL_IMMEDIATE` | `CANCELLED` | Closes open period immediately, supersedes pending changes |
| `ACTIVE` | `EXECUTE_SCHEDULED_CANCELLATION` | `CANCELLED` | Invoked by batch processor on due `cancelAtPeriodEnd` |
| `PAUSED` | `RESUME` | `ACTIVE` | Restores `usage_eligible = true` (re-anchors if period lapsed) |
| `PAUSED` | `CANCEL_IMMEDIATE` | `CANCELLED` | Terminal |
| `PAST_DUE` / `SUSPENDED` | `CANCEL_IMMEDIATE` | `CANCELLED` | Terminal |
| `CANCELLED` / `EXPIRED` | *Any operation* | **Rejected (`409`)** | Strictly terminal; emits `OPERATION_FAILED` audit entry |
