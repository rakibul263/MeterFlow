# Redis Cache, Freshness & Background Refresh Strategy (Phase 9)

## 1. Cache Key Design & Freshness SLA ([LiveSpendCacheService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/application/LiveSpendCacheService.java))

- **Authoritative Truth**: PostgreSQL (`spend_estimates` + live `usage_aggregations` / `pricing_plan_versions` / `tax_rules` / `credit_accounts`). Redis is strictly derived and reconstructible.
- **Tenant-Isolated Key**:
  `meterflow:live-spend:{organizationId}:{customerId}:{subscriptionId}:{subscriptionPeriodId}`
- **60-Second Freshness Guarantees**:
  - `meterflow.livespend.cache-ttl = PT60S`
  - `meterflow.livespend.max-stale-age = PT60S`
  - Every cache read inspects `lastUpdatedAt` via [SpendFreshnessEvaluator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/domain/SpendFreshnessEvaluator.java). Entries older than `maxStaleAge` increment `meterflow.spend.cache.stale`, delete the stale key, and fall back seamlessly to recalculation.
  - Response DTOs always return `lastUpdatedAt`, `fresh`, `cacheHit`, `freshnessStatus` (`FRESH` | `STALE` | `REFRESH_REQUIRED`), and `cacheSource` (`REDIS` | `POSTGRESQL_SNAPSHOT` | `POSTGRESQL`).

---

## 2. Stampede Protection & Redis Outage Resilience

- **Striped Key Locking**: Cold misses acquire one of `256` striped `ReentrantLock` instances (`lockFor(orgId, customerId, subId, periodId)`), double-checking Redis inside the lock so concurrent bursts serialize calculation once while all waiting requests share the fresh snapshot.
- **Graceful Fail-Open Fallback**: Any missing `StringRedisTemplate` or Redis connection error logs a warning, increments `meterflow.spend.cache.miss`, and delegates directly to PostgreSQL without failing API requests.
- **Rate-Limited Manual Refresh ([LiveSpendRefreshRateLimiter.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/application/LiveSpendRefreshRateLimiter.java))**: `POST /api/v1/customer/spend/refresh` enforces Redis Lua fixed-window limiting (`12 requests / PT1M` per `(organizationId, actorUserId)` with bounded JVM fallback during Redis outages), returning HTTP `429 RATE_LIMIT_EXCEEDED` with `Retry-After`.

---

## 3. Event Invalidation & Bounded Refresh Worker ([LiveSpendEventListeners.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/application/LiveSpendEventListeners.java), [LiveSpendRefreshWorker.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/livespend/application/LiveSpendRefreshWorker.java))

- Upstream events (`UsageAggregatedEvent`, `SubscriptionCreated/Changed/PeriodClosed`, `TrialConverted/Expired`, `Credit*`, `InvoiceFinalizedEvent`, `TaxRuleChangedEvent`, `BudgetUpdatedEvent`) mark `spend_estimates.needs_refresh = TRUE`, evict exact Redis keys after commit, and trigger fault-isolated recalculation when `inlineEventRefreshEnabled = true` (`CUSTOM` & initial `eventCount=0` skipped to eliminate loops).
- `LiveSpendRefreshWorker` polls bounded batches (`refresh-batch-size = 50`, `refresh-fixed-delay-ms = 5000`) using `FOR UPDATE SKIP LOCKED`, making worker restarts completely safe and preventing all-customer heap loads.
