# ADR-001: Modular Monolith vs Microservices

- **Status**: Accepted (Structural baseline; continuously verified via Spring Modulith & ArchUnit from Phase 1 onward)
- **Date**: 2026-12-08
- **Related Requirements**: C1, C6, QA2, QA3, FR1–FR10

## Context
MeterFlow is an enterprise-grade usage-based billing platform combining high-throughput telemetry ingestion (`2,000 EPS`), versioned pricing evaluation, subscription lifecycle, partitioned Spring Batch invoicing (`10,000` customers in `<= 10 min`), credit ledgers, dunning, and outbound webhooks. The entire stack must run locally via one-command Docker Compose on an **8 GB RAM laptop** with zero paid external services.

## Problem
How should the backend application be decomposed structurally and deployed to maintain strong domain boundaries, transactional financial consistency, low runtime memory overhead, and high developer velocity without collapsing into a tightly coupled Big Ball of Mud?

## Options Considered
1. **Unstructured Layered Monolith**: Traditional `controller / service / repository` packages across the whole codebase without module boundaries.
   - *Rejected*: Leads to cross-domain repository coupling, cyclic dependencies, and brittle invoice/credit logic.
2. **Distributed Microservices Architecture**: Separate Spring Boot services (`ingestion-svc`, `pricing-svc`, `billing-svc`, `payments-svc`, `webhook-svc`) with separate databases and REST/Kafka communication.
   - *Rejected*: Running 6–10 JVMs, separate PostgreSQL instances, and message brokers exceeds an 8 GB RAM laptop envelope, adds network serialization overhead during 10k-customer billing loops, and forces distributed saga complexity over financial credit/invoice transactions.
3. **Spring Modulith Modular Monolith**: Single Spring Boot 4.x / Java 21 deployment unit partitioned into 12 strictly encapsulated, acyclic modules communicating via public `*.api` interfaces and Spring Modulith transactional domain events.

## Decision
Adopt a **Spring Modulith Modular Monolith** comprising 12 modules (`identity`, `customer`, `metering`, `catalogue`, `subscription`, `invoicing`, `payments`, `notification`, `webhook`, `simulation`, `reporting`, `shared`) enforcing an acyclic DAG and per-module data ownership.

## Reasons
- Guarantees ACID transactions across `Invoice` finalization, `CreditTransaction` reservation, and `EventPublication` without 2PC or compensating sagas.
- Eliminates inter-service HTTP/gRPC latency when evaluating 10,000 customer invoices against `PricingEngine`.
- Fits comfortably inside a single `~2 GB` JVM container alongside PostgreSQL (`~1 GB`) and Redis (`256 MB`) on an 8 GB laptop.
- Automated `ApplicationModules.verify()` and ArchUnit rules provide structural discipline equivalent to service boundaries while retaining easy extraction seams if a module (`metering` or `webhook`) ever needs independent scaling.

## Consequences
- **Positive**: Single Maven build, unified Docker Compose deployment, zero distributed transaction overhead, fast integration testing via Testcontainers, enforced compile/runtime module encapsulation.
- **Negative**: All modules share JVM memory and CPU pools; poorly bounded batch workers or slow outbound webhook HTTP calls could starve ingestion threads unless explicitly isolated by thread/connection budgets.

## Trade-offs
- Exchanges independent per-module runtime scaling (micro-deployments) for transactional simplicity, low memory footprint, and zero-overhead in-process domain calls.

## Risks
- *Resource contention*: Spring Batch billing workers competing with ingestion HTTP threads for HikariCP connections or heap.
  - *Mitigation*: Partitioned thread caps (`4–6` batch workers inside a `30`-connection pool) and outbox-driven non-blocking I/O for webhooks.
- *Boundary erosion*: Developers bypassing `*.api` facades under deadline pressure.
  - *Mitigation*: CI runs `ModularityTests` on every pull request.

## Validation Plan
- Execute `ApplicationModules.of(MeterFlowApplication.class).verify()` and custom ArchUnit dependency checks in Phase 1 and on every subsequent phase commit.
- Verify single-command `docker compose up --build` total container memory under `8 GB` host limits.

## Measured Evidence Required (Future Phases)
- Green `ModularityTests` execution log in CI (Phase 1–14) — *no runtime evidence exists in Phase 0*.
- `docker stats` capture showing `meterflow-app + postgres + redis` total footprint well within `8 GB` RAM during Phase 13 QA2/QA3 combined stress test.
