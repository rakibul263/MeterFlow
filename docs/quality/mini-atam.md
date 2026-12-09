# Mini-ATAM Architectural Evaluation

This Architecture Tradeoff Method (mini-ATAM) evaluation documents MeterFlow's critical **Sensitivity Points** and **Trade-Off Points**, along with how each will be measured and calibrated in later implementation phases.

---

## 1. Identified Sensitivity Points

A **Sensitivity Point** is an architectural parameter or mechanism where a small change significantly alters one or more quality attributes:

| ID | Sensitivity Point | Affected Quality Attribute(s) | Mechanism & Impact |
|---|---|---|---|
| **SP-01** | **Outbox Envelope Granularity** (1 outbox row per event vs 1 chunked outbox row per customer/batch) | **QA2** (Ingestion Latency) & **FR7** (Live Spend Lag) | Writing 1,000 `outbox_events` rows alongside 1,000 `usage_events` doubles write/WAL overhead at 2,000 EPS; chunking into `<= 10` outbox entries per HTTP batch cuts outbox writes by 90–99%. |
| **SP-02** | **Index Count on `usage_events`** | **QA2** (Ingestion Write Speed) vs **QA5** (Raw Event Drilldown) | Every additional B-tree or JSONB GIN index slows down multi-row inserts linearly. Keeping strictly 3 targeted indexes (UUIDv7 PK + `(customer_id, idempotency_key)` + `(customer_id, metric_code, event_timestamp)`) preserves write throughput. |
| **SP-03** | **UUIDv7 vs UUIDv4 Primary Keys** | **QA2** (Ingestion Throughput) & **8 GB RAM Cache Hit Rate** | Random UUIDv4 causes continuous B-tree page splits and buffer pool thrashing inside PostgreSQL's `256 MB` `shared_buffers`; sequential UUIDv7 concentrates writes in the hot tail pages. |
| **SP-04** | **Pre-Aggregated `usage_aggregations` Reads in Batch** | **QA3** (10k Customers in `<= 10 min`) | Scanning 1,000,000 raw `usage_events` per billing run would bottleneck disk I/O; reading materialized `usage_aggregations` reduces billing I/O by orders of magnitude. |
| **SP-05** | **JDBC Connection Release Before Outbound Webhook I/O** | **C1 / QA2 / FR9** | Holding a HikariCP connection open during a 5-second slow customer webhook timeout would drain the 30-connection pool with just 30 stuck webhooks, halting ingestion. Claiming state -> closing TX -> calling HTTP -> recording result eliminates pool exhaustion. |

---

## 2. Identified Architectural Trade-Off Points

A **Trade-Off Point** exists where optimizing one quality attribute degrades another:

### Trade-Off 1: Spring Batch Chunk Size vs Transaction Overhead & Blast Radius
- **Competing Attributes**: **QA3 Throughput** vs **Memory Footprint (8 GB RAM)** & **Fault Recovery Cost**.
- **Analysis**:
  - Large chunks (`250–500` customers): fewer PostgreSQL commits (`20–40` total for 10k customers), maximizing batch speed, *but* hold larger JPA/domain graphs in heap and re-process more items if a single customer fails mid-chunk.
  - Small chunks (`10–20` customers): tiny rollback blast radius and heap footprint, *but* `500–1,000` commit round-trips increase WAL sync overhead.
- **Selected Starting Point (Provisional)**: **`chunkSize = 50`**.
- **Evaluation Plan (Phase 13)**: Benchmark `chunkSize ∈ {25, 50, 100, 200}` across 10,000 customers and measure total runtime, heap `GC` pauses, and retry rollback overhead.

### Trade-Off 2: Billing Worker Concurrency vs Concurrent Ingestion Latency
- **Competing Attributes**: **QA3 Billing Duration** vs **QA2 API Ingestion Latency (`p95 <= 100 ms`)**.
- **Analysis**:
  - Higher Spring Batch partition concurrency (`12–16` threads) compresses billing job duration *but* consumes HikariCP connections, PostgreSQL CPU, and disk IOPS, threatening concurrent `POST /usage-events/batch` latency on an 8 GB laptop.
  - Lower concurrency (`2–4` threads) keeps ingestion latency pristine *but* risks breaching the 10-minute billing window.
- **Selected Starting Point (Provisional)**: **`8` partitions backed by `4–6` worker threads** inside a **`30`-connection HikariCP pool** (`PG max_connections = 100`).
- **Evaluation Plan (Phase 13)**: Run simultaneous k6 `2,000 EPS` ingestion (or steady load) + 10k-customer billing run, sweeping worker count `4 -> 6 -> 8` until both SLAs hold concurrently.

### Trade-Off 3: Live Spend Cache Freshness vs PostgreSQL & CPU Recalculation Load
- **Competing Attributes**: **FR7 Freshness (`<= 1 min`)** & **QA5 Estimate Accuracy** vs **Database CPU Load**.
- **Analysis**:
  - Recomputing `PricingEngine` on *every individual usage event* creates redundant recalculations under 2,000 EPS bursts.
  - Waiting for a long periodic cron (e.g., every 5 minutes) violates the 1-minute freshness SLA.
- **Selected Strategy**: Trigger `LiveSpend` recalculation per **aggregated outbox batch** (plus coalescing per `(customer_id, subscription_id)` inside the batch) with a **`120 s` Redis TTL** and synchronous PostgreSQL fallback on miss.
- **Evaluation Plan (Phase 9/13)**: Inject burst traffic and measure `timestamp(redis_updated) - timestamp(event_received)` (`<= 60 s`) alongside CPU load.

### Trade-Off 4: Dynamic Metric Filter Flexibility vs Query/Execution Complexity
- **Competing Attributes**: **FR2 Configurability** vs **QA2/QA3 Evaluation Speed**.
- **Analysis**:
  - Translating arbitrary user-defined filters (`region`, `api_endpoint`, `properties.*`) into dynamic SQL `JSONB` queries at billing time risks SQL injection, unpredictable query plans, and missing indexes.
  - Hardcoding metrics in Java breaks FR2 config-only flexibility.
- **Selected Strategy**: Store `MetricFilter` predicates relationally (`JSONB` operand) and evaluate them safely in memory during async outbox aggregation, storing materialized totals in `usage_aggregations`.
- **Evaluation Plan (Phase 4 & 13)**: Measure per-event filter throughput in microbenchmarks/load tests (`>= 5,000 events/sec` per worker) and verify dynamic metric update without code edits.

### Trade-Off 5: Raw Event Retention & Exact `UNIQUE_COUNT` vs 8 GB Storage Footprint
- **Competing Attributes**: **QA1 Exact Auditability & `UNIQUE_COUNT` Accuracy** vs **Disk/Index Size on 8 GB Host**.
- **Analysis**:
  - Approximate HyperLogLog saves space *but* violates QA1's exact paisa accuracy requirement.
  - Retaining distinct-value hash sets indefinitely bloats disk across millions of events.
- **Selected Strategy**: Persist exact deduplicated `usage_aggregation_distinct_values` during active/grace windows (`period_end + 90 days`), then retain exact final counts in `usage_aggregations` while allowing safe pruning of historical distinct keys after invoice/grace closure.
- **Evaluation Plan (Phase 13)**: Measure exact PostgreSQL relation + index sizes (`pg_total_relation_size`) after 1,000,000 ingested events.

---

## 3. Sensitivity & Risk Summary
- **No Unvalidated Claims**: All initial thread, batch, and cache numbers remain explicitly **provisional** until Phase 13 empirical execution confirms them inside the Docker Compose `8 GB` memory profile.
