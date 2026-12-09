# Aggregation Performance & Benchmark Report (Phase 4)

## 1. Scalability Architecture

Phase 4 implements the following database and memory optimizations to process large datasets without blocking ingestion:
1. **Per-Window Fine-Grained Locking**: Only a single `(organization, customer, metric, granularity, windowStart, windowEnd, aggregationType)` row is locked (`FOR UPDATE`) during incremental updates, allowing parallel processing across customers and metrics.
2. **Keyset Streaming Recomputation (`O(chunkSize)` heap)**: [JdbcAggregationStore.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/infrastructure/JdbcAggregationStore.java) paginates window reads via `(event_timestamp, id)` keyset tuples (`chunkSize = 500`), batching `aggregation_event_processing` inserts via `jdbcTemplate.batchUpdate(...)` inside the single atomic TX.
3. **Minimal Index Contention**: Dedicated covering indexes (`idx_usage_agg_org_cust_window`, `idx_agg_event_proc_trace`) accelerate traceability reads without slowing hot ingestion writes on `usage_events`.
4. **Derived Redis Optimization**: Optional `UsageAggregationResponse` read cache (`TTL = 60s`, tenant-prefixed key `meterflow:agg:v1:{organizationId}:{aggregationId}`) invalidated strictly post-commit (`TransactionSynchronization.afterCommit`).

---

## 2. Benchmark Scripts Created (`scripts/performance/`)

- [aggregation-smoke.js](file:///Users/shuvo/Programming/Projects/MeterFlow/scripts/performance/aggregation-smoke.js): Verifies `/api/v1/usage/aggregations` read health.
- [aggregation-batch.js](file:///Users/shuvo/Programming/Projects/MeterFlow/scripts/performance/aggregation-batch.js): Exercises `POST /api/v1/usage/aggregations/recompute` and read-only reconciliation passes.
- [aggregation-load.js](file:///Users/shuvo/Programming/Projects/MeterFlow/scripts/performance/aggregation-load.js): Multi-metric, multi-scenario ramp injecting duplicate replays (`~2.5%`) and 24h late arrivals (`~2%`) while polling aggregations concurrently under ingestion load (`10k`–`100k` events).

---

## 3. Execution Status & Environment Blockers

- **Live k6 / PostgreSQL Benchmark Status**: **BLOCKED (Not Executed on Workstation)**.
- **Observed Causes**:
  1. `k6` is not installed locally (`k6 not found`).
  2. Docker Desktop daemon is unresponsive (`/usr/local/bin/docker ps` timed out after `5s`) and host volume `/dev/disk3s5` is full (`~791Mi` available), blocking Testcontainers and `docker compose up --build`.
- **Reporting Integrity**: No throughput, query latency, or memory consumption metrics are fabricated. Live benchmarks must be run via `scripts/performance/README.md` once Docker containers and `k6` are available.
