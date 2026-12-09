# MeterFlow — Phase 9 Performance & Freshness Verification Results

## 1. Test Environment & Host Hardware

| Property | Measured Value |
|---|---|
| CPU | `Apple M1` |
| Physical RAM | `8 GB` (`8589934592` bytes) |
| JVM / Build Toolchain | OpenJDK `25.0.2` (`--release 21`), Apache Maven `3.9.12` |
| Host Disk (`/dev/disk3s5`) | `228 Gi` total, `444 Mi` available (`100%` capacity) |
| Container & k6 CLI Status | `/usr/local/bin/docker ps` hung `>8 s` (`task-2884` cancelled); `k6` CLI absent on host (`which k6` -> not found) |

---

## 2. Measured JVM Benchmark ([LiveSpendBenchmarkTest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/LiveSpendBenchmarkTest.java))

Executed `2,000` full live-spend recalculations (Pricing Engine `FLAT_FEE` + `GRADUATED_TIER` + Spend Aggregator + `TaxEstimationService` 15% VAT + credit offset + budget percentage evaluation):

| Metric | Measured Result (`task-2897`) |
|---|---|
| Iterations | `2,000` |
| Total Elapsed Time | `447 ms` (`~4,474` calculations/s single-thread JVM) |
| Latency `p50` | `111.084 us` (`0.111 ms`) |
| Latency `p95` | `440.458 us` (`0.440 ms`) |
| Latency `p99` | `1665.917 us` (`1.666 ms`) |
| Error Rate | `0.00%` (`0` errors) |

---

## 3. k6 HTTP Load Test Script & Pending Live Execution ([live-spend-load.js](file:///Users/shuvo/Programming/Projects/MeterFlow/scripts/performance/live-spend-load.js))

- **Defined Scenarios**:
  - `spend_current_reads`: ramping arrival rate up to `150 req/s` against `GET /api/v1/customer/spend/current`, verifying `estimate === true` and thresholds `p(95) < 50 ms`, `p(99) < 120 ms`.
  - `spend_breakdown_and_budgets`: constant arrival rate `40 req/s` (`1m`) across `GET /api/v1/customer/spend/breakdown` and `GET /api/v1/customer/budgets`, threshold `p(95) < 100 ms`.
- **Execution Status**: **NOT EXECUTED LIVE** because `k6` is not installed on the host and Docker Compose (`postgres`, `redis`, `meterflow-app`) could not start on the congested disk (`444Mi` free) / hung Docker daemon. Run once host Docker & `k6` are available:
  ```bash
  k6 run -e BASE_URL=http://localhost:8080 -e AUTH_TOKEN=$TOKEN -e ORGANIZATION_ID=$ORG_ID scripts/performance/live-spend-load.js
  ```
- **Freshness Design Verification**: Confirmed via unit/service tests (`LiveSpendServicesAndQa5ReconciliationTest`) that `LiveSpendCacheService` enforces `PT60S` TTL + explicit `maxStaleAge` eviction (`meterflow.spend.cache.stale`), fails open cleanly on `RedisConnectionFailureException`, and `LiveSpendRefreshWorker` polls bounded batches every `5000 ms` (`refresh-batch-size = 50`). End-to-end live wall-clock `< 60 s` Testcontainers ingestion -> Redis refresh measurement in [Phase9LiveSpendEngineIT.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/Phase9LiveSpendEngineIT.java) remains pending container availability.
