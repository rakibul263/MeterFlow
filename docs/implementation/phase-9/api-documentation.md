# Phase 9 Live Spend, Budget & Notification API Reference

All endpoints mount under `/api/v1`, require JWT Bearer authentication (`@SecurityRequirement(name = "BearerAuth")`), resolve tenant context via `X-Organization-Id` (or single active membership), enforce pagination `1 <= size <= 100`, and return RFC 9457 Problem Details on error.

## 1. Live Spend Query & Refresh Endpoints ([LiveSpendController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/api/LiveSpendController.java))

| Method & Endpoint | Permission | Purpose | Key Contract Behavior |
|---|---|---|---|
| `GET /api/v1/customer/spend/current` | `ORG_READ` | Current billing-period spend estimate (`?customerId=&subscriptionId=`) | Returns `estimate=true`, `estimateDisclaimer`, charges, tax, credits, budget status, `lastUpdatedAt`, `fresh`, `cacheHit` |
| `GET /api/v1/customers/{customerId}/live-spend` | `ORG_READ` | Phase 0 customer path alias delegating to current spend | Tenant-isolated read with identical Redis cache & PG fallback |
| `GET /api/v1/customer/spend/breakdown` | `ORG_READ` | Metric-level usage quantity & charge breakdown | Includes `metricName`, `metricCode`, `unit`, allowances & billable quantities |
| `GET /api/v1/customer/spend/history` | `ORG_READ` | Paginated historical period spend summaries (`?page=0&size=20`) | Combines `FINALIZED_INVOICE` (`estimate=false`) and unbilled `LIVE_ESTIMATE_SNAPSHOT` (`estimate=true`) |
| `POST /api/v1/customer/spend/refresh` | `ORG_READ` | Controlled explicit recalculation (`RefreshSpendRequest`) | Rate-limited (`12 / 1m` -> HTTP `429 RATE_LIMIT_EXCEEDED` + `Retry-After`) |

---

## 2. Budget & Alert Endpoints ([BudgetController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/api/BudgetController.java))

| Method & Endpoint | Permission | Purpose | Validation & Errors |
|---|---|---|---|
| `POST /api/v1/customer/budgets` | `BILLING_MANAGE` | Create `CUSTOMER`, `SUBSCRIPTION`, or `METRIC` budget (`Idempotency-Key`) | `budgetAmount > 0`, currency matches subscription (`422`), thresholds `[50,80,100]` default |
| `GET /api/v1/customer/budgets` | `ORG_READ` | List budgets (`customerId`, `subscriptionId`, `metricId`, `scope`, `status`) | Paginated (`1..100`) |
| `GET /api/v1/customer/budgets/{budgetId}` | `ORG_READ` | Get budget details | `404 BUDGET_NOT_FOUND` on cross-tenant access |
| `PATCH /api/v1/customer/budgets/{budgetId}` | `BILLING_MANAGE` | Update name, amount, thresholds, or active status (`@Version`) | Preserves existing `budget_threshold_alerts` rows |
| `DELETE /api/v1/customer/budgets/{budgetId}` | `BILLING_MANAGE` | Soft-deactivate budget (`status=DEACTIVATED`, `active=false`) | Stops new alerts while preserving history |
| `GET /api/v1/customer/budgets/{budgetId}/consumption` | `ORG_READ` | View live consumed amount, remaining budget, % & threshold markers | Triggers fresh calculation if active |
| `GET /api/v1/customer/budgets/{budgetId}/alerts` | `ORG_READ` | Paginated alert history for a budget | Ordered newest/highest threshold first |
| `GET /api/v1/customer/alerts` | `ORG_READ` | Search alerts across organization/customer/budget | Filtered & paginated |

---

## 3. Notification Endpoints ([NotificationController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/notification/api/NotificationController.java))

| Method & Endpoint | Permission | Purpose |
|---|---|---|
| `GET /api/v1/customer/notifications` | `ORG_READ` | List paginated in-app notifications (`customerId`, `status=UNREAD\|READ`) |
| `POST /api/v1/customer/notifications/{notificationId}/read` | `ORG_READ` | Mark an organization notification `READ` with timestamp |
