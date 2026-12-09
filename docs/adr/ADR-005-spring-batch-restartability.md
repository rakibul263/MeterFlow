# ADR-005: Spring Batch Partitioning and Restartability

- **Status**: Provisional (Initial chunk size `50` and partition count `8` / `4–6` workers are tunable starting assumptions pending Phase 13 benchmarks)
- **Date**: 2026-12-08
- **Related Requirements**: FR5, QA3, C5

## Context
MeterFlow must generate draft/finalized, credit-applied, taxed, and line-traceable invoices for **10,000 customers within 10 minutes (`<= 600 s`)** on an 8 GB RAM laptop topology while sustaining concurrent API ingestion and surviving JVM crashes or single-customer failures without creating duplicate invoices.

## Problem
A naive single-threaded loop processing 10,000 customers sequentially risks exceeding the 10-minute SLA, while naive parallel threads risk exhausting PostgreSQL connections, creating duplicate invoices on retry, or losing progress after a crash.

## Options Considered
1. **Custom `@Scheduled` Async Thread Loop**: Manually paginate customers and submit to an `ExecutorService`.
   - *Rejected*: Reinvents job metadata, step execution checkpoints, skip/retry fault tolerance, and crash restartability poorly.
2. **Single-Threaded Spring Batch Chunk Job**:
   - *Rejected*: Insufficient parallelism if per-customer DB round-trips take `> 60 ms` (`10,000 * 60 ms = 600 s`, zero margin).
3. **Partitioned Spring Batch Job + Pre-Staged `billing_run_customers` + Unique Invoice Guard**:

## Decision
Use **Spring Batch** with a two-step partitioned architecture:
1. **Step 1 (`PrepareBillingRunTasklet`)**: Captures deterministic `cutoff_timestamp` and pre-populates `billing_run_customers` (`status = PENDING`, `partition_id = 0..gridSize-1`).
2. **Step 2 (`PartitionedInvoiceGenerationStep`)**: `CustomerRangePartitioner` dispatches `gridSize` partitions (initial tunable assumption: **`8` partitions**, **`4–6` bounded worker threads**, **`chunkSize = 50`**) reading pre-aggregated `usage_aggregations` rather than raw `usage_events`.
3. **Idempotent Restart & Fault Tolerance**: Spring Batch metadata (`BATCH_*`), `billing_run_customers.status`, and PostgreSQL `uq_finalized_periodic_invoice` / `uq_credit_tx_invoice_operation` guarantee zero duplicate invoices/credits on crash restart, while `FaultTolerantStep` isolates single bad customer records (`status = FAILED`) without aborting healthy customers.

## Reasons
- Reading pre-aggregated `usage_aggregations` converts `O(million events)` billing cost into `O(1–10 rows)` per customer.
- Disjoint `partition_id` ownership eliminates lock contention across parallel worker threads.
- Bounded worker pool (`4–6` threads out of HikariCP `max = 30`) prevents connection starvation for concurrent FR1 event ingestion.

## Consequences
- **Positive**: Native crash restartability, deterministic job audit trail (`billing_runs` + `BATCH_JOB_EXECUTION`), clean failure isolation, predictable memory consumption (`< 50 MB` batch working set per chunk).
- **Negative**: Requires maintaining Spring Batch metadata tables via Flyway and careful tuning of `chunkSize` vs worker concurrency.

## Trade-offs
- **Chunk Size vs Blast Radius & Overhead**: Larger chunks (`200`) reduce commit overhead but increase rollback/retry cost and heap pressure on single-item failure; smaller chunks (`10`) increase transaction commit overhead. Starting at `50` balances both.
- **Worker Concurrency vs Ingestion Latency**: More batch threads speed up invoicing but compete with `POST /usage-events/batch` for DB connections and CPU on an 8 GB host.

## Risks
- *Connection pool exhaustion during combined ingestion + billing*:
  - *Mitigation*: Cap batch worker threads at `4–6` inside a `30`-connection HikariCP pool (PostgreSQL `max_connections = 100`).
- *Unmeasured initial sizing*: `8` partitions / `50` chunk size may not be optimal under realistic disk I/O.
  - *Mitigation*: Expose `meterflow.billing.batch.*` as typed `@ConfigurationProperties` (C2) and benchmark systematically in Phase 13.

## Validation Plan
- Phase 7 Testcontainers IT injecting a mid-batch crash (`RuntimeException`/forced stop) and verifying clean restart with 0 duplicate invoices and 100% billing completion.
- Phase 13 QA3 benchmark running 10,000 realistic customers with concurrent k6 ingestion traffic.

## Measured Evidence Required (Future Phases)
- Phase 7 restartability IT output showing pre-crash + post-restart invoice count == exact expected customer count.
- Phase 13 sweep table comparing `chunkSize ∈ {25, 50, 100}` and `workers ∈ {4, 6, 8}` with total run time `<= 600 s` and concurrent ingestion `p95 <= 100 ms`.
