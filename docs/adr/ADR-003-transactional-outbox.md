# ADR-003: Transactional Outbox vs Direct Kafka Integration

- **Status**: Provisional (Architecture chosen for Phase 0–14 baseline; throughput and lag targets pending Phase 13 verification)
- **Date**: 2026-12-08
- **Related Requirements**: FR1, FR2, FR7, FR9, QA2, C1

## Context
MeterFlow requires asynchronous decoupling between batch usage event ingestion (`2,000 EPS`, `p95 <= 100 ms` API ack) and downstream aggregation, live spend recalculation, and webhook dispatch. The project must run via single-command Docker Compose on an 8 GB RAM laptop without paid cloud brokers.

## Problem
Should MeterFlow introduce Apache Kafka (with ZooKeeper/KRaft) in Phase 1 for event streaming, or use a database-backed Transactional Outbox + asynchronous worker pool while keeping the architecture broker-extensible?

## Options Considered
1. **Direct Apache Kafka Integration**: Ingestion controllers/services publish batches directly to Kafka topics; Kafka consumers aggregate usage.
   - *Rejected for baseline*: Running Kafka + Schema/Admin overhead consumes `1–2 GB` extra RAM on an 8 GB laptop, introduces dual-write failure modes (DB commit succeeds while Kafka publish fails or vice versa) unless paired with an outbox/CDC anyway, and adds operational complexity before measured load proves PostgreSQL outbox insufficient.
2. **Pure In-Memory Async Queue (`@Async` / `BlockingQueue`)**:
   - *Rejected*: Crashes or restarts discard queued events in JVM heap, breaking zero-lost-billing guarantees.
3. **Transactional Outbox (`outbox_events` + Spring Modulith `event_publication`) + Bounded Worker Pool**:

## Decision
Implement **Transactional Outbox + Asynchronous Workers** as the primary eventing backbone:
- **Hot Telemetry Pipeline**: `BatchIngestionService` persists `usage_events` and chunked `outbox_events` inside the **same PostgreSQL transaction**; `OutboxUsageProcessor` workers poll via `SELECT ... FOR UPDATE SKIP LOCKED`.
- **Cross-Module Domain Events**: `invoicing`, `payments`, and `subscription` publish domain events via Spring Modulith's transactional `event_publication` table and `@ApplicationModuleListener`.
- **Broker Extensibility**: `OutboxEvent` carries a broker-neutral envelope (`aggregate_type`, `aggregate_id`, `event_type`, `payload` JSONB, `correlation_id`), allowing future replacement of the polling worker with a Kafka producer or Debezium CDC without touching ingestion or domain logic.

## Reasons
- Guarantees **at-least-once durable delivery** with zero dual-write split-brain.
- Saves `~1.5 GB` RAM and container startup complexity on the 8 GB laptop constraint.
- Chunking outbox envelopes (e.g., 1 outbox entry per ingested customer/batch chunk of up to 100–250 event IDs) keeps ingestion write amplification low so `p95 <= 100 ms` remains achievable.

## Consequences
- **Positive**: Zero lost events across crashes; simplified single-DB operational footprint; seamless evolution seam to Kafka if scale demands.
- **Negative**: Polling intervals introduce minor sub-second to multi-second downstream aggregation lag (`OutboxProcessor` latency vs instant push); requires scheduled cleanup of `PUBLISHED` outbox rows.

## Trade-offs
- Trades ultra-low-latency multi-consumer Kafka stream replay for operational simplicity, lower memory usage, and atomic ACID persistence on a single PostgreSQL instance.
- **Escalation Trigger**: If Phase 13 testing reveals `outbox_events` polling causes `p95 > 100 ms` ingestion latency or sustained backlog growth at `2,000 EPS` that cannot be resolved via chunked outbox tuning, introducing Kafka (KRaft) becomes justified by measured evidence.

## Risks
- *Outbox table bloat / polling contention*: Unpruned `PUBLISHED` rows or high lock contention among worker threads.
  - *Mitigation*: Partial index `WHERE status = 'PENDING'`, `FOR UPDATE SKIP LOCKED`, chunked batch outbox rows, and periodic pruning of `PUBLISHED` rows (`> 7 days`).
- *Poison-pill events blocking queue*: One bad event looping infinitely.
  - *Mitigation*: Exponential retry backoff capped at 5 attempts -> `DEAD_LETTER` isolation + Micrometer alert.

## Validation Plan
- Phase 4 Testcontainers crash-recovery test verifying interrupted outbox batches resume idempotently.
- Phase 13 k6 benchmark measuring both **API ack latency** (`p95 <= 100 ms`) and **outbox aggregation lag** (`p95 <= 5 s`).

## Measured Evidence Required (Future Phases)
- Phase 13 k6 latency percentiles and `meterflow.outbox.processing.lag` metrics proving 2,000 EPS ingestion and sub-minute live spend freshness without Kafka.
