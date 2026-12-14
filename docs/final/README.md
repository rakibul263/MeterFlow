# MeterFlow — Final Documentation & Defence Package (`docs/final/`)

Central index for Phase 14 academic project documentation, consolidated architecture decisions, empirical QA disclosures, operational runbooks, and the 15-minute live technical defence suite.

---

## Core Project & Technical Documentation

| Document | Purpose & Scope |
|---|---|
| [MeterFlow Final Project Report](MeterFlow-Final-Project-Report.md) | Comprehensive formal engineering report (Chapters 1–6): billing complexity analysis, FR1–FR10 / QA1–QA5 / C1–C12 traceability matrix, updated 14-module C4 architecture, PostgreSQL `V1`–`V12` (`87` tables) schema analysis, and complete module implementation record. |
| [Design Patterns & Architecture Decisions](design-patterns-and-architecture-decisions.md) | Code-verified design pattern matrix (`Strategy`, `Template Method`, `Registry`, `Composite`, `Visitor`, `State`, `Builder`, `Adapter`, `Observer`, `Specification`) and consolidated `ADR-001`..`ADR-006`. |
| [Financial Correctness & Invariants](financial-correctness-and-invariants.md) | Decimal precision (`DECIMAL128`, single `HALF_EVEN` rounding, zero floats via ArchUnit), database column precision, idempotency conservation, `PT72H` grace bounds, `V7`/`V8` immutability triggers, and `0.0000%` QA5 parity. |
| [Testing & Quality Assurance](testing-and-quality-assurance.md) | `58`-class test pyramid (`45` `*Test` + `13` `*IT`), verified `161/161` & Testcontainers results, candid `PARTIAL` / `NOT YET EXECUTED` QA1/QA2/QA3 disclosure, and `DEF-001`..`DEF-006` defect remediation log. |
| [Security & Reliability](security-and-reliability.md) | Dual-channel JWT + CSRF cookie model, RBAC & anti-IDOR tenant isolation, refresh token family revocation, AES-256-GCM webhook encryption, SSRF/DNS-rebinding guards, recovery guarantees, and verification boundary. |
| [Installation & Deployment Guide](installation-and-deployment.md) | Prerequisites, `.env.example` / profile configuration, one-command `compose.yaml` (`~3.3 GiB` container cap), Maven build/test targets, and service URLs. |
| [API & Demonstration Guide](api-and-demonstration-guide.md) | Complete index of all `27` REST API groups + `3` MVC portal controllers and reproducible terminal/browser walkthrough steps. |
| [Development History & Change Request](development-history-and-change-request.md) | Verifiable `git log` history (`fe274aa`, `8f99a9a`), candid `C11` history disclosure, `C10` Pending Instructor Input status + QA4 readiness proof, and engineering verification narrative. |
| [Limitations & Future Work](limitations-and-future-work.md) | Candid summary of pending Phase 13 full-stack loads, missing `api_keys`, mocked gateways, absent formal pentest certification, and prioritized roadmap. |
| [Final Documentation Audit](final-documentation-audit.md) | Section 18–20 repository cross-check, link integrity check, secret scan verification, and readiness verdict. |

---

## 15-Minute Academic Defence Suite (`defence-preparation/`)

| Document | Purpose & Scope |
|---|---|
| [Presentation Outline](defence-preparation/presentation-outline.md) | Timed 15-minute allocation (`10:30` across 10 slides + `4:30` live demonstration). |
| [Slide Deck Content](defence-preparation/slide-content.md) | Focused executive bullets aligned cleanly to verified metrics and class contracts. |
| [Speaker Script](defence-preparation/speaker-script.md) | Natural slide-by-slide spoken script paced for a crisp 15-minute delivery. |
| [Live Demo Script](defence-preparation/live-demo-script.md) | Executable local verification commands (readiness, JWT setup, `202`/`207` idempotency, Admin trace/simulator, Customer spend/budgets) and contingencies. |
| [Viva Question Bank (`85` Q&As)](defence-preparation/viva-question-bank.md) | Deep categorized technical defence bank covering all 10 system domains (`Q1`–`Q85`). |
| [Architecture Deep Dive](defence-preparation/architecture-deep-dive.md) | Quick reference for low-level questions on `UNNEST`, `SKIP LOCKED`, `DECIMAL128`, Spring Batch restarts, FEFO credits, SSRF DNS checks, and Day `1/3/7` dunning. |
| [Defence Checklist](defence-preparation/defence-checklist.md) | Pre-presentation container, test command, documentation honesty, and oral checks. |
