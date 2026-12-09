# Plan Change & Proration Engine (Phase 6)

## 1. Change Timing & Policy Controls (`POST /api/v1/subscriptions/{subscriptionId}/changes`)

Active subscriptions support upgrades, downgrades, seat quantity changes, and plan version migrations regulated by [SubscriptionManagementService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/application/SubscriptionManagementService.java) and [MeterFlowSubscriptionProperties.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/application/MeterFlowSubscriptionProperties.java):

| Mode (`ChangeTiming`) | Effective Timing | Proration Generated | Effect on Subscription & Period |
|---|---|---|---|
| `IMMEDIATE` | `effectiveAt` (defaults to current clock) inside `[currentPeriodStart, currentPeriodEnd]` | Yes (`ProrationAdjustmentEntity` persisted `1:1`) | Updates plan version & seat count immediately; syncs open period's `pricing_plan_version_id`; supersedes pending EOP changes |
| `END_OF_PERIOD` | `currentPeriodEnd` | No (`prorationAdjustment = null`) | Persists `PENDING` `SubscriptionChangeEntity`; duplicate target `(planVersionId, seatCount)` rejected (`409`); distinct newer request marks older `PENDING` change `SUPERSEDED` |

### Eligibility & Validation Guards
1. **State Gate**: Only `ACTIVE` subscriptions permit plan/seat changes (`409 INVALID_STATE_TRANSITION` otherwise, and EOP changes are blocked if `cancelAtPeriodEnd == true`).
2. **Plan & Version Gate**: Target version must be `PUBLISHED` on an `ACTIVE` plan (`422 PLAN_VERSION_NOT_ELIGIBLE`).
3. **Currency & Billing Cycle**: Mixed currency rejected via `CurrencyMismatchException` (`422`); cross-cycle switching (`MONTHLY <-> ANNUAL`) rejected with `422 UNSUPPORTED_BILLING_CYCLE`.
4. **Immediate Downgrade Policy**: When `meterflow.subscription.allow-immediate-downgrades=false`, immediate downgrades throw `422 INVALID_SUBSCRIPTION_CHANGE` directing callers to `END_OF_PERIOD`.
5. **Cancellation of Scheduled Change**: `DELETE /api/v1/subscriptions/{subscriptionId}/changes/{changeId}` marks a `PENDING` change `CANCELLED` prior to rollover.

---

## 2. Deterministic Proration Mathematics ([ProrationCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/domain/ProrationCalculator.java))

Only recurring components marked `proratable = true` participate in mid-cycle proration:

$$\text{recurringAmount} = \sum_{\text{FLAT\_FEE, proratable}} \text{flatAmount} + \sum_{\text{PER\_SEAT, proratable}} (\text{seatPrice} \times \text{seatCount})$$

Metered usage components (`PER_UNIT`, `GRADUATED_TIER`, `VOLUME_TIER`, `PACKAGE`) remain usage-driven during the period rather than prorated up front.

### Exact Nanosecond Time-Ratio Arithmetic ([ADR-004](../adr/ADR-004-money-and-precision.md))

1. Validate `effectiveAt` lies within `[periodStart, periodEnd]`.
2. Compute exact nanosecond durations: `totalNanos = periodEnd - periodStart`, `remainingNanos = periodEnd - effectiveAt`.
3. Compute unrounded fraction at `MathContext.DECIMAL128`: `rawFraction = remainingNanos / totalNanos`.
4. Multiply without premature rounding:
   - `rawUnusedOld = oldRecurringAmount * rawFraction`
   - `rawRemainingNew = newRecurringAmount * rawFraction`
5. Apply **single-point `RoundingMode.HALF_EVEN` scale-2** via `Money.ofNonNegative(...)`:
   - `unusedOldValue = roundHalfEven2(rawUnusedOld)`
   - `remainingNewValue = roundHalfEven2(rawRemainingNew)`
   - `netAdjustment = remainingNewValue - unusedOldValue`
6. Persist full inputs, 12-decimal `prorationFraction`, unrounded values inside `trace_payload`, `roundingMode = "HALF_EVEN"`, and `calculatedAt` in `proration_adjustments` (Phase 7 Invoicing reads positive charges or negative credits directly without re-implementing proration math).
