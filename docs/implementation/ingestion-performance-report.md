# Usage Event Ingestion Performance Report (Phase 3)

## 1. High-Throughput Architectural Design (QA2 Readiness)

Target requirement QA2: `2,000` events/sec with `p95 <= 100 ms` API acknowledgement latency.

Implemented optimizations in Phase 3:
1. **Single-Round-Trip Bulk Persistence (`JdbcUsageEventStore`)**: Uses PostgreSQL `UNNEST(...) ... ON CONFLICT (organization_id, idempotency_key) DO NOTHING RETURNING id, idempotency_key` to insert up to `1,000` events in one SQL statement (eliminating per-event JPA persistence loops).
2. **Batched Metric Lookup**: Loads all referenced `metric_definitions` per batch in one `IN` query rather than N+1 lookups.
3. **Minimal Hot-Write Indexing**: Avoids GIN indexing on `usage_events.properties`; appends monotonically with Java-generated UUIDv7 primary keys.
4. **Chunked Transactional Outbox**: Groups up to `250` accepted event references per `outbox_events` row via JDBC batching ([JdbcOutboxService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/infrastructure/JdbcOutboxService.java)), polling asynchronously with `FOR UPDATE SKIP LOCKED`.
5. **Bounded Connection Pool & Hibernate Batching**: `application.yml` configures HikariCP (`maximum-pool-size: 30`, `minimum-idle: 5`) and Hibernate JDBC `batch_size: 100`, `order_inserts: true`, `order_updates: true`.

---

## 2. Benchmark Suite Created (`scripts/performance/`)

- [ingestion-smoke.js](file:///Users/shuvo/Programming/Projects/MeterFlow/scripts/performance/ingestion-smoke.js): Basic functional smoke check (`10` events/request, `2` VUs, `15s`).
- [ingestion-batch.js](file:///Users/shuvo/Programming/Projects/MeterFlow/scripts/performance/ingestion-batch.js): Sequential batch size comparison across `100`, `500`, and `1,000` events/request.
- [ingestion-load.js](file:///Users/shuvo/Programming/Projects/MeterFlow/scripts/performance/ingestion-load.js): Ramp workload (`5` -> `20` -> `0` VUs) injecting `~3%` exact duplicate keys and `~2%` 36-hour-old events targeting `p95 <= 100 ms`.
- [README.md](file:///Users/shuvo/Programming/Projects/MeterFlow/scripts/performance/README.md): Execution instructions and environment parameters.

---

## 3. Execution Status & Environment Constraints

- **Live k6 Execution Status**: **BLOCKED (Not Executed on Current Workstation)**.
- **Observed Causes**:
  1. `k6` binary is not installed on this workstation (`which k6` returned `k6 not found`).
  2. Docker Desktop daemon is unresponsive (`docker ps` timed out after `5s`) and host volume `/dev/disk3s5` is at `100%` capacity (`791Mi` free), preventing launching the `docker compose up --build` stack for local load execution.
- **Reporting Accuracy**: No throughput, RPS, EPS, `p50`, `p95`, or `p99` figures are claimed or extrapolated here; QA2 target verification must be executed once `k6` and Docker containers are active (e.g., via CI or after host disk recovery).
