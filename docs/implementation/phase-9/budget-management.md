# Customer Budget Management Policy (Phase 9)

## 1. Budget Scopes & Rules ([BudgetService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/application/BudgetService.java))

| Scope (`BudgetScope`) | Target Fields | Consumed Amount Definition (`PRE_TAX_ACCRUED_SPEND`) |
|---|---|---|
| `CUSTOMER` | `subscriptionId = null`, `metricId = null` | Sum of `max(0, estimatedPreTaxAmount)` across active/trialing subscriptions for `(organizationId, customerId)` in matching `currency` |
| `SUBSCRIPTION` | `subscriptionId != null`, `metricId = null` | `max(0, estimatedPreTaxAmount)` for the referenced subscription's matching period |
| `METRIC` | `metricId != null` (optional `subscriptionId`) | Sum of `estimatedCharge` across `metricBreakdown` lines matching `metricId` in matching `currency` (and `subscriptionId` if pinned) |

### Validation & Concurrency Invariants
- `budgetAmount` must strictly exceed `0` both before and after scale-2 `HALF_EVEN` rounding (`chk_cb_amount_pos`).
- `currency` (`BDT`/`USD`) must match the pinned subscription's currency (or customer's active subscription currency when omitted) (`422 CURRENCY_MISMATCH`).
- Threshold list defaults to `[50, 80, 100]`; custom threshold lists are normalized strictly ascending and distinct within `[1, 1000]` ([BudgetThresholdCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/domain/BudgetThresholdCalculator.java)).
- Updates via `PATCH /api/v1/customer/budgets/{budgetId}` enforce `@Version` optimistic locking (`409` on lost updates) and **never alter historical rows in `budget_threshold_alerts`**.
- Soft deactivation (`DELETE /api/v1/customer/budgets/{budgetId}`) transitions `active = false`, `status = DEACTIVATED`, `deactivated_at = now`, preventing any future alert emissions while preserving audit history.
