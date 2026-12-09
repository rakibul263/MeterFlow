# Late-Event Correction, Recomputation & Reconciliation (Phase 4)

## 1. Late-Arriving Event Attribution & Correction

When a late event arrives within the Phase 3 `72-hour` grace window (`late_arrival_status = LATE_WITHIN_GRACE`):
- Window selection uses **`usage_events.event_timestamp`** in UTC (never `ingested_at`), routing the correction directly into the historical window affected.
- Events quarantined beyond grace (`EXPIRED_BEYOND_GRACE` / `BEYOND_GRACE_WINDOW`) are never applied to automated aggregation totals.
- Updating an existing window increments `result_revision` monotonically and records a `LATE_EVENT_CORRECTION` entry in `aggregation_revisions` capturing `previous_value`, `new_value`, `previous_event_count`, `new_event_count`, and `trigger_event_id`.
- Transitioning `usage_events.processing_status` sets `LATE_ADJUSTMENT` when `late_arrival_status == LATE_WITHIN_GRACE` (and `PROCESSED` otherwise), preparing Phase 7 adjustment invoicing cleanly.

---

## 2. Streaming Window Recomputation & Atomic Publication

Implemented in [AggregationTransactionalExecutor.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/AggregationTransactionalExecutor.java) and orchestrated by [AggregationQueryAndRecomputationService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/AggregationQueryAndRecomputationService.java):

1. **Advisory Concurrency Lock**: Acquires PostgreSQL `pg_advisory_xact_lock(hashtext(...))` scoped to `(orgId, customerId, metricId, granularity, windowStart, windowEnd)`, serializing overlapping recomputations cleanly.
2. **Bounded-Memory Streaming**: Streams `usage_events` using keyset cursor pagination `(event_timestamp, id)` in chunks of `meterflow.aggregation.recompute-chunk-size` (`500` rows per page) into [AggregationAccumulator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/domain/AggregationAccumulator.java), flushing `aggregation_event_processing` in bounded chunks inside the active transaction without loading unbounded events onto JVM heap.
3. **Rollback-Safe Atomic Publication**: All deletes (`clearStateForAtomicRecompute`) and staged inserts occur inside one uncommitted PostgreSQL transaction while readers continue seeing the prior committed row under `READ COMMITTED`. If recomputation fails mid-run, [RunAuditService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/RunAuditService.java) commits `status = FAILED` in a `REQUIRES_NEW` transaction while PostgreSQL rolls back all partial aggregation writes untouched.

---

## 3. Independent Reconciliation & Discrepancy Policy

Calling `POST /api/v1/usage/aggregations/recompute` with `"reconcileOnly": true`:
- **Read-Only Audit (`applyCorrectionsOnMismatch: false`)**: Independently streams all window events from `usage_events`, compares `aggregated_value` (numeric `compareTo`), `event_count`, and `LATEST_VALUE` metadata against the stored `usage_aggregations` row, increments `meterflow.aggregation.reconciliation.mismatches`, and marks `aggregation_runs.status = COMPLETED_WITH_MISMATCHES` preserving `ReconciliationMismatchDto` entries in `mismatch_details` JSONB — **never silently overwriting mismatches**.
- **Controlled Correction (`applyCorrectionsOnMismatch: true`)**: When discrepancies are found, executes atomic rebuild with `AggregationRevisionReason.RECONCILIATION_CORRECTION` and records `corrected = true` alongside preserved revision history.
