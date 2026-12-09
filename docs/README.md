# MeterFlow — Phase 0 Architecture & Planning Documentation

Welcome to the technical architecture foundation for **MeterFlow**, an enterprise-grade Usage-Based Billing Platform built as a **Spring Modulith Modular Monolith** on **Java 21**, **Spring Boot 4.x**, **PostgreSQL**, **Flyway**, and **Redis**, sized to run cleanly inside an **8 GB RAM Docker Compose** envelope.

> **Current Project Status**: **Phase 0 Complete** (Architecture & Planning only). Implementation begins in Phase 1 upon explicit authorization.

---

## Documentation Directory

### 1. Requirements & Traceability
- [Functional Requirements (FR1–FR10)](./requirements/functional-requirements.md) — Granular resolution of ingestion, idempotency, 72h late events, metrics, pricing, subscriptions, Spring Batch billing, credits, live spend, dunning, webhooks, and plan versions.
- [Quality Attributes (QA1–QA5)](./requirements/quality-attributes.md) — Engineering mechanisms for 1M-event accuracy, 2,000 EPS ingestion (`p95 <= 100 ms`), 10k-customer billing (`<= 10 min`), pricing agility, and 1-call transparency.
- [Common Engineering Requirements (C1–C12)](./requirements/common-requirements.md) — Docker Compose, profiles/config, OpenAPI/RFC 9457, observability, testing, ArchUnit/Modulith verification, and defence readiness.
- [Requirement Traceability Matrix](./requirements/traceability-matrix.md) — End-to-end mapping from every requirement (`FR1–10`, `QA1–5`, `C1–12`) to modules, ADRs, schema, APIs, tests, and evidence.

### 2. System, Module & Behavioral Architecture
- [System Architecture Overview](./architecture/architecture-overview.md) — Modular Monolith rationale, transaction boundaries, external integrations, and **Target Maven Project Structure (Section 23)**.
- [Module Dependency Map](./architecture/module-dependencies.md) — Strict acyclic DAG across all 12 Spring Modulith modules, entity ownership, events, and forbidden dependencies.
- [C4 Context Diagram](./architecture/context-diagram.md) — Actors, external usage producers, mock payment gateway, and webhook receivers.
- [C4 Container Diagram](./architecture/container-diagram.md) — Docker containers vs logical execution engines inside `meterflow-app`.
- [C4 Component Diagrams & Pricing UML](./architecture/component-diagrams.md) — Internal component architectures for Metering, Catalogue/Pricing (with full UML class diagram), Subscription, Invoicing, Payments/Dunning, and Webhooks.
- [Behavioral Data Flows & State Machines](./architecture/data-flow.md) — Sequence and state diagrams for ingestion, 72h late window, subscription lifecycle, proration, Spring Batch billing, Redis live spend, dunning retries, and webhook delivery.
- [Security Architecture](./architecture/security-architecture.md) — Dual auth (JWT, API Keys, Sessions + CSRF), BCrypt, IDOR tenant isolation, rate limiting, and webhook SSRF protection.

### 3. Database & Financial Domain Design
- [Entity-Relationship Diagrams (ERD)](./database/erd.md) — Domain-grouped Mermaid ERDs covering all conceptual entities and cross-module financial linkages.
- [Data Dictionary](./database/data-dictionary.md) — Complete specification (PK, attributes, FKs, uniques, indexes, relationships, retention) for every table.
- [Constraints, Indexing & Retention](./database/constraints-and-indexes.md) — UUIDv7, UTC `TIMESTAMPTZ`, optimistic locking, pagination strategy, and the **4 critical uniqueness constraints**.
- [Financial Data Model](./database/financial-data-model.md) — `Money` value object, `BDT`/`USD` precision, `DECIMAL128` + `HALF_EVEN` rounding policy, financial invariants, immutable `DRAFT -> FINALIZED` invoices, and independent reference recomputation.

### 4. REST API Contract & Security Governance
- [REST API Contract (`/api/v1`)](./api/api-contract.md) — All 17 endpoint groups with methods, roles, fields, validations, pagination, and idempotency rules.
- [REST API JSON Examples](./api/api-examples.md) — Realistic request/response JSON payloads (batch partial acceptance, metrics, versioned plans, subscriptions, invoices, 1-call explain, credits, webhooks, simulation).
- [Error Conventions (RFC 9457)](./api/error-conventions.md) — `ProblemDetail` schema, canonical HTTP/errorCode map, and sample payloads.
- [Role-Permission Matrix](./security/role-permission-matrix.md) — RBAC permissions across `SUPER_ADMIN`, `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER`, and API keys.
- [Security Threat Model](./security/threat-model.md) — Security threat register (`THR-01`–`THR-10`) covering access control, IDOR, replay, forgery/SSRF, SQLi, and DoS.

### 5. Architecture Decision Records (ADRs) & Design Patterns
- [ADR-001: Modular Monolith vs Microservices](./adr/ADR-001-modular-monolith.md)
- [ADR-002: PostgreSQL as Financial Source of Truth](./adr/ADR-002-postgresql-source-of-truth.md)
- [ADR-003: Transactional Outbox vs Direct Kafka](./adr/ADR-003-transactional-outbox.md)
- [ADR-004: Money Value Object & Financial Precision](./adr/ADR-004-money-and-precision.md)
- [ADR-005: Spring Batch Partitioning & Restartability](./adr/ADR-005-spring-batch-restartability.md)
- [ADR-006: Redis Caching Strategy for Live Spend](./adr/ADR-006-redis-live-spend.md)
- [Design Pattern Justification Matrix](./patterns/pattern-justification.md) — Justification for Strategy, Composite, Visitor, State, Template Method, Builder, and Observer.

### 6. Quality Engineering, Planning & Decisions
- [Quality Attribute Utility Tree](./quality/utility-tree.md) — Quantitative quality scenarios (`UT-01`–`UT-08`).
- [Mini-ATAM Evaluation](./quality/mini-atam.md) — Sensitivity points and architectural trade-off evaluation plans.
- [Performance & Quality Verification Strategy](./quality/performance-test-strategy.md) — Phase 13 test methodology for `QA1`–`QA5`.
- [Technical Risk Register](./planning/risk-register.md) — 15 prioritized engineering risks with mitigations, detections, and verification tests.
- [Implementation Roadmap (Phases 0–14)](./planning/implementation-roadmap.md) — Step-by-step phase deliverables, dependencies, and exit criteria.
- [Phase 0 Acceptance Criteria](./planning/phase-0-acceptance-criteria.md) — Signed Phase 0 verification checklist.
- [Open Technical Questions](./decisions/open-technical-questions.md) — Unresolved Phase 1 dependency checks, provisional tuning parameters, and business policy clarifications.
