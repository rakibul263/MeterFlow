# Security & Multi-Tenant Isolation Model (Phase 9)

## 1. Access Control & Tenant Enforcement
- **JWT Authentication**: All Phase 9 endpoints inherit `SecurityConfig` stateless JWT Bearer authentication (`401 AUTHENTICATION_REQUIRED` when unauthenticated).
- **Server-Side Organization Resolution**: [LiveSpendOrganizationContextResolver.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/application/LiveSpendOrganizationContextResolver.java) and [NotificationOrganizationContextResolver.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/notification/application/NotificationOrganizationContextResolver.java) resolve `organizationId` strictly from authenticated memberships via `OrganizationAccessApi`.
- **RBAC Permission Boundaries**:
  - `ORG_READ` (`OWNER`, `ADMIN`, `BILLING_ADMIN`, `DEVELOPER`, `VIEWER`): Read spend estimates, metric breakdowns, period history, budget consumption, alert history, notifications, and rate-limited manual `/spend/refresh`.
  - `BILLING_MANAGE` (`OWNER`, `BILLING_ADMIN`): Create, modify, and deactivate customer budgets (`VIEWER` and `DEVELOPER` rejected with HTTP `403 ACCESS_DENIED`).

---

## 2. IDOR, Cache Poisoning & Abuse Protections
- **Strict Tenant Scoping**: Supplying a `subscriptionId`, `customerId`, `budgetId`, or `notificationId` belonging to another organization returns `404` (`SUBSCRIPTION_NOT_FOUND`, `BUDGET_NOT_FOUND`, `NOTIFICATION_NOT_FOUND`) — zero existence leakage.
- **Tenant-Prefixed Cache Keys & Defensive Verification**: Redis cache keys include `{organizationId}:{customerId}:{subscriptionId}:{periodId}` and `LiveSpendCacheService.getFresh` asserts exact `organizationId` & `customerId` equality inside deserialized payloads before returning a cache hit.
- **Abuse Rate Limiting**: `POST /api/v1/customer/spend/refresh` enforces `12 requests / PT1M` via Redis fixed-window script (with bounded JVM fallback), preventing arbitrary expensive recalculations.
- **No Unbounded Metric Labels**: [LiveSpendMetrics.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/application/LiveSpendMetrics.java) exposes 9 low-cardinality `meterflow.spend.*` and `meterflow.budget.*` Micrometer counters/timers without customer/subscription IDs.
