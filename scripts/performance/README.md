# MeterFlow Usage Ingestion Performance Tests (k6)

Reproducible k6 scripts verifying Phase 3 batch ingestion throughput, latency percentiles (`p50`, `p95`, `p99`), idempotent duplicate suppression (`~3%`), and late-arrival handling (`~2%`).

## Prerequisites

1. Running MeterFlow stack (`docker compose up --build`) with PostgreSQL and Redis healthy.
2. Authenticated Bearer token (`AUTH_TOKEN`) belonging to a user with `OWNER` or `DEVELOPER` permission (`API_INTEGRATION_MANAGE`).
3. Active billable metric matching `METRIC_CODE` (e.g., `API_REQUESTS` with `COUNT` or `SUM` aggregation).

## Environment Variables

- `BASE_URL`: Target base URL (default: `http://localhost:8080`)
- `AUTH_TOKEN`: Valid Bearer JWT access token (required)
- `ORGANIZATION_ID`: Optional `X-Organization-Id` header when user holds multiple active organizations
- `METRIC_CODE`: Active metric code in target organization (default: `API_REQUESTS`)
- `CUSTOMER_ID`: Downstream customer UUID (default: `019446a0-1000-7000-8000-000000000001`)
- `BATCH_SIZE`: Events per HTTP request for `ingestion-load.js` (default: `100`)

## Scenarios

1. **Smoke test (`ingestion-smoke.js`)** — verifies end-to-end 10-event ingestion:
   ```bash
   k6 run -e AUTH_TOKEN="$AUTH_TOKEN" scripts/performance/ingestion-smoke.js
   ```
2. **Batch sizing suite (`ingestion-batch.js`)** — tests batches of `100`, `500`, and `1,000` events:
   ```bash
   k6 run -e AUTH_TOKEN="$AUTH_TOKEN" scripts/performance/ingestion-batch.js
   ```
3. **Throughput + Duplicate + Late-Arrival Ramp (`ingestion-load.js`)** — ~3% duplicate events, ~2% 36h-old events, staged VU ramp targeting `2,000 EPS` and `p95 <= 100ms`:
   ```bash
   k6 run -e AUTH_TOKEN="$AUTH_TOKEN" -e BATCH_SIZE=100 scripts/performance/ingestion-load.js
   ```

## Phase 4 Aggregation Benchmark Scenarios

4. **Aggregation Read Smoke (`aggregation-smoke.js`)** — queries organization aggregations:
   ```bash
   k6 run -e AUTH_TOKEN="$AUTH_TOKEN" scripts/performance/aggregation-smoke.js
   ```
5. **Controlled Recomputation & Reconciliation (`aggregation-batch.js`)** — exercises `/recompute` and read-only reconciliation runs (`METRIC_ID` required):
   ```bash
   k6 run -e AUTH_TOKEN="$AUTH_TOKEN" -e METRIC_ID="$METRIC_ID" scripts/performance/aggregation-batch.js
   ```
6. **Concurrent Ingestion + Incremental/Read Load (`aggregation-load.js`)** — ingests `10,000`–`100,000` multi-metric events (including duplicate replays and 24h-old late arrivals) while polling `/api/v1/usage/aggregations` concurrently:
   ```bash
   k6 run -e AUTH_TOKEN="$AUTH_TOKEN" -e METRIC_CODES="API_REQUESTS,AI_TOKENS" scripts/performance/aggregation-load.js
   ```

## Phase 5 Pricing Benchmark Scenarios

7. **Pricing Calculation & Trace Load (`pricing-calculation-load.js`)** — executes `POST /api/v1/pricing/calculations` and retrieves `GET /api/v1/pricing/calculations/{id}/trace` over pre-aggregated customer windows:
   ```bash
   k6 run -e AUTH_TOKEN="$AUTH_TOKEN" -e CUSTOMER_ID="$CUSTOMER_ID" -e PLAN_VERSION_ID="$PLAN_VERSION_ID" scripts/performance/pricing-calculation-load.js
   ```

