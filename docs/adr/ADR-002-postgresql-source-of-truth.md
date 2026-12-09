# ADR-002: PostgreSQL as the Financial Source of Truth

- **Status**: Accepted (Core persistence baseline; performance envelope provisional pending Phase 13 load tests)
- **Date**: 2026-12-08
- **Related Requirements**: FR1, FR5, FR6, FR7, QA1, QA2, QA3

## Context
MeterFlow processes high-volume raw usage telemetry (`1,000,000+` events, `2,000 EPS`), exact financial calculations (`BDT` and `USD` to 1 paisa/cent), prepaid credit balances, and immutable invoices. Redis is also present in the stack for sub-minute live spend caching.

## Problem
Should MeterFlow split raw usage or live financial balances across Redis/NoSQL stores as primary records, or enforce PostgreSQL as the single authoritative transactional system of record for all telemetry, financial ledgers, and state transitions?

## Options Considered
1. **Redis-Primary Balances / Counters with Periodic Flush to SQL**: Accumulate live usage and credit deductions in Redis and flush asynchronously to PostgreSQL.
   - *Rejected*: Risk of data loss or split-brain inconsistency on Redis eviction or crash (`allkeys-lru`), violating zero-duplicate-billing and auditable ledger requirements.
2. **Separate NoSQL Store (MongoDB/Cassandra) for Usage Events + PostgreSQL for Billing**:
   - *Rejected*: Adds operational complexity and memory pressure to an 8 GB laptop and loses single-transaction atomic writes between `usage_events` and `outbox_events`.
3. **PostgreSQL as Single Financial & Telemetry Source of Truth (with Redis Strictly as Derived Cache)**:

## Decision
Designate **PostgreSQL** (managed via **Flyway** SQL migrations) as the **sole authoritative source of truth** for raw usage events, idempotency constraints, metric aggregations, pricing versions, subscriptions, invoices, credit accounts/transactions, dunning retries, and webhooks. Redis acts strictly as a reconstructible cache and non-financial rate-limiter.

## Reasons
- ACID transactions enforce critical uniqueness invariants directly in storage (`uq_usage_events_customer_idempotency`, `uq_finalized_periodic_invoice`, `uq_credit_tx_invoice_operation`, `uq_wh_delivery_event_endpoint`).
- Native `NUMERIC(19,4)` / `NUMERIC(24,6)` exact decimal types eliminate binary floating-point rounding drift.
- `JSONB` stores dynamic event properties, metric filters, and `calculation_breakdown` snapshots efficiently alongside relational FKs.
- `TIMESTAMPTZ` guarantees deterministic UTC period boundaries and 72-hour late-event windows.

## Consequences
- **Positive**: Zero split-brain reconciliation bugs; 100% crash recovery via WAL; full relational traceability from `InvoiceLine` back to `UsageEvent`s; fewer runtime containers (`<= 1 GB` RAM for PostgreSQL).
- **Negative**: Hot write tables (`usage_events`, `outbox_events`) must be tuned carefully (JDBC batch inserts, UUIDv7 PKs, minimal indexes) so PostgreSQL sustains `2,000 EPS` alongside batch billing queries.

## Trade-offs
- Trades unbounded horizontal NoSQL write scaling for strict relational consistency, zero duplicate billing guarantees, and simpler 8 GB local deployment.

## Risks
- *Write amplification / index bloat*: Over-indexing `usage_events` or using random UUIDv4 keys could degrade `p95 <= 100 ms` ingestion latency.
  - *Mitigation*: Time-ordered UUIDv7 keys, strictly 3 hot indexes on `usage_events`, zero GIN index on `properties`, and multi-row JDBC `INSERT ... ON CONFLICT DO NOTHING`.

## Validation Plan
- Phase 3 & 4 Testcontainers integration tests verifying concurrency uniqueness under multi-threaded duplicate races.
- Phase 13 QA1 (1,000,000 events) and QA2 (2,000 EPS) benchmarks against containerized PostgreSQL (`1 GB` memory cap).

## Measured Evidence Required (Future Phases)
- Testcontainers concurrency pass logs proving 0 duplicate events/invoices/credits (Phases 3, 7, 8) — *not yet implemented*.
- Phase 13 k6 + PostgreSQL `pg_stat_statements` benchmark report proving sustained `>= 2,000 EPS` at `p95 <= 100 ms` within the `1 GB` container allocation.
