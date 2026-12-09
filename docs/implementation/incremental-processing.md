# Incremental Aggregation, Idempotency & Concurrency Control (Phase 4)

## 1. Execution Triggers & Recovery

1. **Event-Driven Incremental Trigger**: [UsageOutboxRelay.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/UsageOutboxRelay.java) publishes [UsageEventAccepted.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/api/UsageEventAccepted.java) after transaction commit; `@EventListener` in [IncrementalAggregationService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/IncrementalAggregationService.java) processes each event in an isolated `@Transactional` unit.
2. **Checkpoint Catch-Up Worker**: [AggregationCatchupService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/AggregationCatchupService.java) polls `usage_events WHERE processing_status = 'PENDING'` in keyset order `(ingested_at, id)`, recovering events missed across JVM restarts or outbox crashes, advancing `aggregation_checkpoints` (`GLOBAL_PENDING_USAGE_EVENTS`), and auditing runs in `aggregation_runs`.

---

## 2. Concurrency & Lost-Update Prevention

Instead of coarse global `SERIALIZABLE` transactions, [JdbcAggregationStore.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/infrastructure/JdbcAggregationStore.java) serializes concurrent writers strictly at the `(organization, customer, metric, granularity, windowStart, windowEnd, aggregationType)` row level:

1. **Atomic Row Creation**: `INSERT INTO usage_aggregations (...) ON CONFLICT (...) DO NOTHING` guarantees concurrent workers never collide on initial window creation.
2. **Per-Window Row Lock**: `SELECT ... FROM usage_aggregations WHERE ... FOR UPDATE` locks solely that single target customer+metric+window row so other customers, metrics, and windows execute concurrently with zero lock contention.
3. **Database Idempotent Claim**: Inside the locked transaction, `INSERT INTO aggregation_event_processing (...) ON CONFLICT (aggregation_id, usage_event_id) DO NOTHING`:
   - If inserted (`rows == 1`), applies incremental delta (`SUM`, `COUNT`, `MAXIMUM`, `UNIQUE_COUNT` via `ON CONFLICT DO NOTHING` on `usage_aggregation_distinct_values`, or `LATEST_VALUE` timestamp/UUID comparison).
   - If skipped (`rows == 0`), aborts update cleanly with zero changes to `aggregated_value`, `event_count`, or `result_revision`.
4. **Redis Cache Invalidation**: [AggregationCacheService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/AggregationCacheService.java) registers `TransactionSynchronization.afterCommit()` eviction so rollbacks never evict valid snapshots and stale uncommitted values cannot enter Redis.

---

## 3. Crash-Safety Matrix

| Failure Scenario | Behavior Guarantee |
|---|---|
| Worker crash after partial batch | Committed events are marked in `aggregation_event_processing`; catch-up/outbox retries skip them (`ON CONFLICT DO NOTHING`) and resume remaining `PENDING` events. |
| Transient DB error mid-event | Uncommitted `@Transactional` unit rolls back; `usage_events.processing_status` stays `PENDING` and `OutboxRelay` reschedules exponential retry. |
| Duplicate `UsageEventAccepted` | Blocked atomically by `uq_agg_event_proc_scope (aggregation_id, usage_event_id)` — zero double counting. |
| Concurrent incremental + catch-up | Serialized by `FOR UPDATE` on `usage_aggregations` + `ON CONFLICT DO NOTHING` claim check. |
