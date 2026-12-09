# MeterFlow — Customer Account Suspension and Conservative Reactivation

## 1. Customer Payment Account Model vs Tenant Organization

- Suspending an entire `Organization` (`V2`) would lock out tenant operators and customer portals under `OrganizationAuthorizationService`.
- Instead, customer billing standing is isolated per `(organization_id, customer_id)` in `customer_payment_accounts` (`ACTIVE`, `PAST_DUE`, `SUSPENDED`) with full immutable transitions recorded in `customer_payment_status_history`.

## 2. Subscription Lifecycle Integration (`SubscriptionDunningApi`)

Phase 6 already provisioned `PAST_DUE` and `SUSPENDED` in [V6__init_subscription_management.sql](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/db/migration/V6__init_subscription_management.sql). Phase 10 adds:
- `SubscriptionOperation`: `MARK_PAST_DUE`, `SUSPEND_FOR_NON_PAYMENT`, `REACTIVATE_FROM_DUNNING`
- `SubscriptionStateMachine`: validates `ACTIVE -> PAST_DUE -> SUSPENDED -> ACTIVE` while rejecting transitions out of `PAUSED`, `CANCELLED`, `EXPIRED`.
- [SubscriptionDunningCommandService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/application/SubscriptionDunningCommandService.java): transitions subscription rows under `FOR UPDATE` locks, preserves `usageEligible = true` during `PAST_DUE` grace Days 1–7, disables `usageEligible = false` upon `SUSPENDED`, restores `usageEligible = true` on `ACTIVE` reactivation, and writes `subscription_history` + `audit_logs` + `SubscriptionChangedEvent`.

## 3. Conservative Multi-Invoice Reactivation Guard

Handled in [AccountStandingEvaluator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/domain/AccountStandingEvaluator.java) and [CustomerAccountStandingCoordinator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/application/CustomerAccountStandingCoordinator.java):

- On every dunning recovery, full payment, write-off, or administrative hold release, the coordinator locks the customer's payment account and queries **all unresolved dunning records** (`PAST_DUE`, `RETRYING`, `SUSPENDED`) for `(organization_id, customer_id)`:
  - Any `manualSuspensionHold = true` OR any remaining `SUSPENDED` dunning keeps customer account in `SUSPENDED` (`REACTIVATION_BLOCKED` on manual release attempts while open dunning remains).
  - If suspended dunning cleared but another invoice remains `PAST_DUE`/`RETRYING`, customer standing adjusts cleanly to `PAST_DUE` — **never prematurely reactivating to `ACTIVE`**.
  - Only when `openDunnings.isEmpty()` AND `!manualSuspensionHold` does `customer_payment_accounts` transition back to `ACTIVE` and call `SubscriptionDunningApi.reactivateCustomerSubscriptionsFromDunning(...)`.
