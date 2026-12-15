# MeterFlow

[![MeterFlow CI](https://github.com/rakibul263/MeterFlow/actions/workflows/ci.yml/badge.svg)](https://github.com/rakibul263/MeterFlow/actions/workflows/ci.yml)

**Enterprise Usage-Based Billing Engine for SaaS and API Products**

MeterFlow is a multi-tenant, usage-based billing platform built with **Java 21**, **Spring Boot 4.0.10**, **Spring Modulith 2.0.8**, **Spring Batch**, **PostgreSQL 17**, **Flyway**, **Redis 7**, and **Thymeleaf + vanilla JavaScript (zero-dependency canvas charts)**. It covers the full meter-to-cash lifecycle in **BDT** and **USD**:

> **Ingest usage → aggregate exactly → price with immutable plan versions → bill subscriptions in batch → finalize invoices with VAT → apply prepaid credits → collect payments with dunning → deliver HMAC-signed webhooks → monitor live spend and budgets → simulate alternative pricing.**

The repository ships with a **Docker Compose stack**, an **API-based demo data seeder** that creates a complete realistic tenant, and an **Admin Console** plus **Customer Portal** so anyone can explore the whole product from a browser.

---

## Table of Contents

1. [Open the Running Demo Right Now](#1-open-the-running-demo-right-now)
2. [What Problem Does MeterFlow Solve?](#2-what-problem-does-meterflow-solve)
3. [Core Features](#3-core-features)
4. [How MeterFlow Works (Concepts & Architecture)](#4-how-meterflow-works-concepts--architecture)
5. [End-to-End Billing Lifecycle](#5-end-to-end-billing-lifecycle)
6. [Tech Stack](#6-tech-stack)
7. [Quick Start with Docker](#7-quick-start-with-docker)
8. [Seed the Demo Data](#8-seed-the-demo-data)
9. [What the Demo Tenant Contains](#9-what-the-demo-tenant-contains)
10. [Click-by-Click Walkthrough (Admin Console & Customer Portal)](#10-click-by-click-walkthrough-admin-console--customer-portal)
11. [REST API Walkthrough with curl](#11-rest-api-walkthrough-with-curl)
12. [Configuration Reference](#12-configuration-reference)
13. [Financial Correctness Guarantees](#13-financial-correctness-guarantees)
14. [Testing & Build Commands](#14-testing--build-commands)
15. [Project Structure](#15-project-structure)
16. [Documentation Index](#16-documentation-index)
17. [Troubleshooting & FAQ](#17-troubleshooting--faq)

---

## 1. Open the Running Demo Right Now

If the Docker stack is running locally (`http://localhost:8080`):

| What | URL |
|---|---|
| Login page | http://localhost:8080/login |
| Admin Console | http://localhost:8080/admin |
| Customer Portal | http://localhost:8080/portal |
| Pricing Simulator | http://localhost:8080/admin/simulator |
| Swagger UI (dev profile) | http://localhost:8080/swagger-ui.html |
| Readiness probe | http://localhost:8080/actuator/health/readiness |

**Demo credentials** (created by the seeder):

```text
Email    : demo@meterflow.dev
Password : MeterFlow#2026!
Organization: MeterFlow Demo Labs (slug: meterflow-demo-labs)
```

The demo user owns the organization, so after signing in it can access **both** the Customer Portal and the Admin Console. Use the **“Switch to Admin Console”** / **“Switch to Customer Portal”** link at the top of the left sidebar.

> First time? Follow [Section 7 Quick Start](#7-quick-start-with-docker) and [Section 8 Seed the Demo Data](#8-seed-the-demo-data), then use the click-by-click tour in [Section 10](#10-click-by-click-walkthrough-admin-console--customer-portal).

### Published Packages

Every `v*` tag runs the [MeterFlow Release workflow](.github/workflows/release.yml), which runs the full test suite and then publishes:

**Maven — GitHub Packages** (`com.meterflow:meterflow`):

```xml
<repositories>
  <repository>
    <id>github</id>
    <url>https://maven.pkg.github.com/rakibul263/MeterFlow</url>
  </repository>
</repositories>

<dependencies>
  <dependency>
    <groupId>com.meterflow</groupId>
    <artifactId>meterflow</artifactId>
    <version>1.0.0</version>
  </dependency>
</dependencies>
```

> GitHub Packages requires a `~/.m2/settings.xml` `<server>` entry with id `github` and a PAT with `read:packages` (the release workflow authenticates the same way with `GITHUB_TOKEN`).

**Container — GitHub Container Registry** (the same image the Compose stack runs; it needs PostgreSQL + Redis, so pair it with this repo's `compose.yaml`):

```bash
docker pull ghcr.io/rakibul263/meterflow-app:1.0.0
docker pull ghcr.io/rakibul263/meterflow-app:latest
```

**GitHub Release** — the executable Spring Boot JAR (`meterflow-<version>-exec.jar`) is attached to each [release](https://github.com/rakibul263/MeterFlow/releases/latest) together with auto-generated release notes.

---

## 2. What Problem Does MeterFlow Solve?

SaaS and API companies cannot bill purely by flat subscriptions when customers consume API calls, AI tokens, storage, seats, and batch jobs at different rates. Usage-based billing requires correct handling of:

- **High-volume usage ingestion** with idempotency and duplicate protection.
- **Late-arriving usage events** and exact re-aggregation.
- **Complex pricing** (flat fees, per-unit, graduated and volume tiers, packages, per-seat, free allowances, minimum commitments).
- **Subscription lifecycle** (trials, proration, upgrades/downgrades, pause/resume/cancel).
- **Batch invoicing** with immutable finalized invoices, tax calculation, and credit application.
- **Prepaid credits** with an append-only ledger, credit notes, disputes, and corrections.
- **Real-time spend visibility** with budgets and threshold alerts.
- **Payments and dunning** for failed collections.
- **Webhooks** with secure signing and durable retry delivery.
- **Pricing what-if simulations** without mutating historical invoices.

MeterFlow implements all of these as a **modular monolith** (`14` acyclic modules verified by Spring Modulith and ArchUnit) so the domain logic is transactionally consistent in one deployable process while module boundaries remain enforceable.

---

## 3. Core Features

| Area | Capabilities |
|---|---|
| **Identity & Tenancy** | Registration, login, refresh-token rotation and revocation, JWT API authentication, HttpOnly session + CSRF for browser UI, organizations, memberships, RBAC (`OWNER` → `VIEWER`), platform admin role, per-tenant isolation via `X-Organization-Id`. |
| **Metric Catalogue** | `SUM`, `COUNT`, `MAXIMUM`, exact `UNIQUE_COUNT`, `LATEST_VALUE` aggregations; property filters; metric archival. |
| **Usage Ingestion** | Batch up to `1,000` events via PostgreSQL `UNNEST ... ON CONFLICT DO NOTHING`, SHA-256 payload hashing, `(organization_id, idempotency_key)` deduplication, `202 Accepted` / `207 Multi-Status` conflict isolation, chunked transactional outbox. |
| **Aggregation Engine** | Incremental processing from outbox, `DAILY`/`MONTHLY` windows, crash-recovery catch-up, full recomputation with revision history, reconciliation, traceability API. |
| **Pricing Engine** | Immutable `PUBLISHED` plan versions (`409` on edit), `6` charge types (`FLAT_FEE`, `PER_UNIT`, `GRADUATED_TIER`, `VOLUME_TIER`, `PACKAGE`, `PER_SEAT`), free allowances, minimum commitments, proration, `DECIMAL128` math, single `HALF_EVEN` scale-2 rounding. |
| **Subscriptions** | Trials, active/paused/cancelled lifecycle, renewal scheduler, period rollover, immediate and scheduled plan changes, seconds-based proration, per-period history. |
| **Billing & Invoices** | Partitioned Spring Batch billing runs (`8` partitions, `4` workers), draft invoices, idempotent finalization with sequential numbers, `EXCLUSIVE`/`INCLUSIVE` VAT, invoice lines/tax lines, immutability triggers, full calculation trace. |
| **Credits & Adjustments** | Prepaid credit grants, append-only ledger, FEFO credit expiration, credit application to invoices, credit notes, disputes, approval-gated correction requests, late-event adjustment detection. |
| **Live Spend & Budgets** | Redis `PT60S` cached spend estimates with PostgreSQL fallback, plan-aware proration and minimum commitment impact, background refresh worker, budgets, deduplicated `50%` / `80%` / `100%` threshold alerts, notifications. |
| **Payments & Dunning** | Mock payment provider, full and partial payments, idempotent payment attempts, Day `1/3/7` dunning retries, payment standing (`ACTIVE` → `SUSPENDED`), write-off, hold/release. |
| **Webhooks** | HMAC-SHA256 signed deliveries, secret rotation with grace period, SSRF and DNS-rebinding protection, delivery attempts, retries with exponential backoff, replay, dead-letter state. |
| **Pricing Simulator** | Read-only historical comparison of an actual finalized invoice against an alternative published plan version, including tax comparison and revision drift detection. |
| **Web UI** | Thymeleaf Admin Console (`17` routes) and Customer Portal (`12` routes) with session auth, CSRF protection, RBAC-aware controls, accessible canvas charts with table fallbacks, responsive layout. |

---

## 4. How MeterFlow Works (Concepts & Architecture)

### 4.1 Core Concepts

| Concept | Meaning |
|---|---|
| **Organization** | Tenant boundary. Every resource is scoped to an organization. Requests pass `X-Organization-Id` and membership is verified. |
| **Customer** | A billing subject identified by a UUID inside an organization (there is no separate customer profile table; customers are referenced by usage, subscriptions, invoices, credits, budgets). |
| **Metric** | A billable quantity definition (e.g. `API_CALLS`, `AI_TOKENS`) with an aggregation type and optional property filters. |
| **Usage Event** | Raw measured quantity for a customer + metric + timestamp + idempotency key. |
| **Aggregation** | The deterministic rolled-up value of a metric for a customer over a window (`DAILY` or `MONTHLY`), with revision history and source-event traceability. |
| **Pricing Plan / Version** | Plan metadata plus immutable versions of charge components. A version moves `DRAFT` → validated → `PUBLISHED`, after which it cannot be edited. |
| **Subscription** | A customer's enrollment in a published plan version, with billing cycle, seat count, optional trial, periods, and lifecycle status. |
| **Billing Run** | A Spring Batch job that evaluates eligible closed periods and creates draft invoices. |
| **Invoice** | Draft or finalized bill built from recurring + usage charges and tax. Finalization assigns a sequential number and freezes the invoice. |
| **Credit Account** | Prepaid balance for a customer + currency, backed by an append-only ledger and FEFO grant expirations. |
| **Live Spend** | A non-final, continuously refreshed estimate of the current billing period's charges. |
| **Budget** | A spend guardrail for a customer with threshold alerts at `50%`, `80%`, and `100%`. |
| **Payment / Dunning** | Collection attempt against a finalized invoice; failures enter a retry schedule. |
| **Webhook** | Outbound HTTP event delivery with HMAC signature, durable delivery record, and retry/replay controls. |
| **Simulation** | Read-only comparison of a past invoice against an alternative plan version. |

### 4.2 Module Architecture

MeterFlow is a **modular monolith** with `14` modules. Modules communicate only through `*.api` facades and Spring application events; `ModularityTests` and `ArchitectureRulesTest` enforce acyclicity and isolation.

```mermaid
flowchart LR
    reporting --> identity & customer & metering & catalogue & subscription & invoicing & credits & livespend & payments & notification & webhook & simulation
    simulation --> catalogue & invoicing & metering & customer
    webhook --> customer & invoicing & payments & livespend
    notification --> customer & livespend & payments
    payments --> customer & invoicing & subscription
    livespend --> customer & metering & catalogue & subscription & invoicing & credits
    credits --> customer & invoicing & metering
    invoicing --> customer & metering & catalogue & subscription
    subscription --> customer & catalogue
    catalogue --> customer & metering
    metering --> customer
    customer --> identity
    identity & customer & metering & catalogue & subscription & invoicing & credits & livespend & payments & notification & webhook & simulation & reporting --> shared
```

| Module | Responsibility |
|---|---|
| `shared` | Security, error handling (`RFC 9457 ProblemDetail`), outbox, clock/UUID providers, observability, async executor, common APIs. |
| `identity` | Users, passwords, JWT access/refresh tokens, UI session authentication API. |
| `customer` | Organizations, memberships, roles, onboarding, organization access control. |
| `metering` | Metrics, usage ingestion, outbox relay, incremental aggregation, catch-up, recomputation, traceability. |
| `catalogue` | Pricing plans, immutable plan versions, charge configurations, validation, publication. |
| `subscription` | Subscriptions, trials, periods, lifecycle actions, proration, renewal scheduler. |
| `invoicing` | Spring Batch billing runs, invoices, finalization, tax rules, invoice traces, immutability. |
| `credits` | Credit accounts, grants, ledger, applications, credit notes, disputes, corrections, late adjustments. |
| `livespend` | Live spend estimates, cache/refresh, budgets, threshold alerts, notifications. |
| `payments` | Payment attempts, mock provider, dunning, payment standing, write-offs. |
| `notification` | Customer notifications from domain events. |
| `webhook` | Endpoints, secrets, event ingestion, signed delivery, retries, replay. |
| `simulation` | Historical invoice vs alternative plan simulation engine. |
| `reporting` | Admin Console & Customer Portal MVC controllers, query services, UI session context. |

### 4.3 Runtime Components

```mermaid
flowchart LR
    U[Browser / API Client] -->|HTTP :8080| APP[MeterFlow Spring Boot App]
    APP -->|authoritative state<br/>Flyway V1–V12| PG[(PostgreSQL 17<br/>host :15432)]
    APP -->|cache / rate limits| RD[(Redis 7<br/>host :16379)]
    APP -->|outbound HTTPS| WH[Webhook receivers]
    subgraph Background workers inside app
      OR[Usage outbox relay]
      CS[Aggregation catch-up]
      SS[Subscription scheduler]
      LS[Live spend refresh]
      WS[Webhook delivery scheduler]
      DS[Dunning scheduler]
      XS[Credit expiration scheduler]
      BS[Spring Batch billing workers]
    end
```

- **PostgreSQL** is the single source of truth for events, aggregations, pricing, ledgers, invoices, outbox, jobs, dunning, and webhooks. Schema is migrated automatically by **Flyway** (`V1`–`V12`).
- **Redis** is strictly a non-authoritative cache/accelerator (live spend cache, metric/pricing caches, auth rate limiting) with TTLs and PostgreSQL fallback.
- **Transactional outbox** separates high-throughput ingestion from aggregation (`outbox_events` claimed with `FOR UPDATE SKIP LOCKED` by a scheduled relay). Spring Modulith event publication (`event_publication`) handles internal domain-event listeners asynchronously using a bounded executor.

---

## 5. End-to-End Billing Lifecycle

1. **Catalogue setup** — Create metrics (e.g. `API_CALLS` with `SUM`), then create a pricing plan, add a version with charge components, validate it, and publish it.
2. **Ingestion** — Clients submit usage batches with per-event `idempotencyKey`. Valid events are stored and queued in the outbox; duplicates are ignored; conflicting payloads for an existing key are isolated.
3. **Aggregation** — The outbox relay publishes accepted batches; the aggregation engine applies filters and updates `DAILY`/`MONTHLY` aggregates incrementally with revision tracking. Late events within the grace window (`PT72H`) trigger revision increments and late-adjustment evaluation.
4. **Subscription** — Create a subscription for a customer against a published plan version (optionally with a trial). The subscription scheduler closes ended periods and opens the next ones.
5. **Billing run** — Trigger `POST /api/v1/billing-runs`. Spring Batch partitions eligible subscriptions, evaluates pricing against the aggregated usage for the closed period, and creates `DRAFT` invoices (or finalizes them when `autoFinalize=true`).
6. **Finalization** — Finalizing a draft invoice assigns a sequential invoice number, freezes amounts, records history, and publishes events (`InvoiceFinalizedEvent`, outbox event).
7. **Credits** — Prepaid credits can be granted to a customer; applying credits to a finalized invoice reduces its outstanding balance via an append-only ledger.
8. **Payment** — Pay a finalized invoice (full or partial) through `POST /api/v1/invoices/{invoiceId}/pay`. Successful payments mark the invoice paid; failures create payment attempts and enter Day `1/3/7` dunning.
9. **Live spend & budgets** — During the open period, live spend estimates are recalculated by background workers and manual refresh. Budget consumption crossing `50%`, `80%`, or `100%` creates deduplicated alerts and notifications.
10. **Webhooks** — Domain events produce durable webhook deliveries to active endpoints with HMAC-SHA256 signatures, retries, and replay capability.
11. **Simulation** — Compare a finalized invoice against an alternative published plan version without changing any billing data.

---

## 6. Tech Stack

| Layer | Technology |
|---|---|
| Language / Runtime | Java 21 |
| Framework | Spring Boot 4.0.10, Spring Modulith 2.0.8, Spring Batch, Spring Security, Spring Data JPA/JDBC |
| Database | PostgreSQL 17 (Flyway migrations `V1`–`V12`) |
| Cache | Redis 7 |
| API docs | Springdoc OpenAPI / Swagger UI (dev & local profiles) |
| Web UI | Thymeleaf, vanilla JavaScript modules, zero-dependency canvas charts, custom CSS design system |
| Build | Maven Wrapper (`./mvnw`), multi-stage Dockerfile (Eclipse Temurin 21 JDK → JRE) |
| Testing | JUnit 5, Mockito, Testcontainers (PostgreSQL + Redis), ArchUnit, Spring Modulith verification |
| Demo seeding | Python 3.9+ standard library script (`scripts/demo-data/seed_demo_data.py`) |

---

## 7. Quick Start with Docker

### 7.1 Prerequisites

- **Docker Desktop / Docker Engine + Compose v2**
- At least **~3.3 GiB** available for containers (`postgres` 1 GiB cap, `redis` 256 MiB cap, `app` 2 GiB cap)
- **Python 3.9+** (standard library only) to run the demo seeder
- Free host ports: `8080` (app), `15432` (PostgreSQL), `16379` (Redis) — or change the host port variables in `.env`
- **Java 21** and Maven only if you want to build/test outside Docker

### 7.2 Start the Stack

```bash
# 1. Create your local environment file (never commit .env)
cp .env.example .env

# 2. Build the image and start PostgreSQL, Redis, and MeterFlow
docker compose up --build -d

# 3. Wait for readiness (look for {"status":"UP"})
curl -fsS http://localhost:8080/actuator/health/readiness

# 4. Check containers
docker compose ps
```

Expected containers:

| Container | Image | Host port |
|---|---|---|
| `meterflow-app` | locally built `meterflow-meterflow-app:latest` | `8080` |
| `meterflow-postgres` | `postgres:17-alpine` | `15432` → container `5432` |
| `meterflow-redis` | `redis:7-alpine` | `16379` → container `6379` |

> Host ports `15432` and `16379` are chosen so the demo stack does not conflict with a local PostgreSQL/Redis already bound to `5432`/`6379`. Override with `DB_HOST_PORT` and `REDIS_HOST_PORT` in `.env`.

### 7.3 Seed the Demo Data

```bash
python3 scripts/demo-data/seed_demo_data.py
```

The script waits for application readiness, registers/authenticates `demo@meterflow.dev`, creates the `MeterFlow Demo Labs` organization, and seeds the complete demo tenant through the public REST API. See [Section 8](#8-seed-the-demo-data) for details.

### 7.4 Open the Application

- Login: http://localhost:8080/login (`demo@meterflow.dev` / `MeterFlow#2026!`)
- Admin Console: http://localhost:8080/admin
- Customer Portal: http://localhost:8080/portal
- Swagger UI: http://localhost:8080/swagger-ui.html

### 7.5 Stop / Reset

```bash
# Stop containers, keep database volume
docker compose down

# Stop and wipe demo database (fresh start)
docker compose down -v

# View application logs
docker compose logs -f meterflow-app
```

### 7.6 Run Without Docker (Optional)

Requires Java 21, PostgreSQL 17, and Redis 7 reachable from your machine.

```bash
./mvnw -B -DskipTests package
SPRING_PROFILES_ACTIVE=dev \
  DB_HOST=localhost DB_PORT=5432 DB_NAME=meterflow DB_USERNAME=meterflow DB_PASSWORD=meterflow \
  REDIS_HOST=localhost REDIS_PORT=6379 \
  java -jar target/meterflow-*-exec.jar
```

---

## 8. Seed the Demo Data

### 8.1 Why an API Seeder?

MeterFlow enforces financial invariants in application services, immutable plan versions, Spring Batch invoicing, append-only credit ledgers, outbox events, and database triggers. The seeder calls the **real REST APIs** instead of inserting raw SQL, so the resulting data is exactly what the product itself could produce and exercises the actual flows (ingestion → outbox → aggregation → billing → finalization → credit application → payment → simulation).

### 8.2 Usage

```bash
python3 scripts/demo-data/seed_demo_data.py
python3 scripts/demo-data/seed_demo_data.py --base-url http://localhost:8080
python3 scripts/demo-data/seed_demo_data.py --skip-billing   # catalogue/subscriptions/usage only
```

Overridable via flags or environment variables:

| Flag | Environment variable | Default |
|---|---|---|
| `--base-url` | `METERFLOW_BASE_URL` | `http://localhost:8080` |
| `--email` | `DEMO_EMAIL` | `demo@meterflow.dev` |
| `--password` | `DEMO_PASSWORD` | `MeterFlow#2026!` |
| `--first-name` | `DEMO_FIRST_NAME` | `Demo` |
| `--last-name` | `DEMO_LAST_NAME` | `Owner` |
| `--organization` | `DEMO_ORGANIZATION` | `MeterFlow Demo Labs` |
| `--organization-slug` | `DEMO_ORGANIZATION_SLUG` | `meterflow-demo-labs` |

### 8.3 What the Seeder Does (in order)

1. Waits for `/actuator/health/readiness`, then logs in or registers the demo owner and resolves/creates the organization.
2. Creates the `BD_VAT` tax rule (15% exclusive VAT).
3. Creates `5` metrics: `API_CALLS` (SUM), `AI_TOKENS` (SUM), `STORAGE_GB` (MAXIMUM), `ACTIVE_SEATS` (LATEST_VALUE), `BATCH_JOBS` (SUM).
4. Creates and publishes `2` pricing plans with version `v1`: `GROWTH_BDT` and `STARTER_BDT`.
5. Ingests historical + current-period usage **before** creating subscriptions (so events are on time for their periods and not quarantined by the 72-hour late-arrival grace rule). It waits for events to process and aggregation to settle.
6. Creates `4` subscriptions (Acme, Nova, Zen on `GROWTH_BDT`; Orbit on `STARTER_BDT` in a 14-day trial) and waits briefly for the subscription scheduler to close the historical period and open the current period.
7. Creates budgets (`Acme monthly guardrail` 10,000 BDT, `Nova monthly guardrail` 8,000 BDT), grants Acme a 5,000 BDT prepaid credit, and registers a demo webhook endpoint.
8. Runs one Spring Batch billing run (`autoFinalize=false`), producing `3` draft invoices. Finalizes Acme's and Nova's invoices, applies Acme's 5,000 BDT credit, and pays both invoices through the mock payment provider. **Zen's invoice is intentionally left as DRAFT** so you can demonstrate finalization and payment in the UI.
9. Creates a read-only pricing simulation comparing Acme's finalized Growth invoice against the Starter plan.

### 8.4 Idempotency & Runtime

- **Safe to re-run.** Existing users, org, tax rule, metrics, plans, usage events (skipped if already present), subscriptions, budgets, credit account, webhook endpoint, invoices/payments, and simulation are reused rather than duplicated.
- **Takes roughly 1–2 minutes** on a fresh database because it waits for background schedulers (subscription period rollover, aggregation catch-up, event listener drain) and processes usage in small chunks.
- To start completely fresh: `docker compose down -v && docker compose up -d`, wait for readiness, then run the seeder again.

---

## 9. What the Demo Tenant Contains

### 9.1 Tax Rule, Metrics & Plans

| Item | Details |
|---|---|
| Tax rule | `BD_VAT` — 15% `EXCLUSIVE` VAT |
| Metrics | `API_CALLS` (SUM), `AI_TOKENS` (SUM), `STORAGE_GB` (MAXIMUM), `ACTIVE_SEATS` (LATEST_VALUE), `BATCH_JOBS` (SUM) |
| `GROWTH_BDT` (BDT, monthly, published v1) | Platform fee `FLAT_FEE` 2,500 BDT; API calls `PER_UNIT` 0.40/call; AI tokens `GRADUATED_TIER` 0.0050 / 0.0030 / 0.0015 with 100,000 free tokens/month; Storage `VOLUME_TIER` 12 / 10 / 8 BDT per GB (100 / 500 GB breaks); Active seats `PER_SEAT` 300 BDT/seat; Batch jobs `PACKAGE` 100 jobs for 250 BDT (CEILING); plan minimum commitment 5,000 BDT |
| `STARTER_BDT` (BDT, monthly, published v1) | Starter platform fee `FLAT_FEE` 500 BDT; API calls `PER_UNIT` 0.90/call; AI tokens `PER_UNIT` 0.0060/token with 50,000 free tokens/month |

### 9.2 Customers & Subscriptions

Customer IDs are fixed UUIDs so demo links are repeatable.

| Customer | Customer UUID | Plan | Seats | Subscription | Scenario |
|---|---|---|---|---|---|
| **Acme Analytics** | `019446b0-0000-7000-8000-000000000101` | `GROWTH_BDT` | 12 | `ACTIVE` | Historical closed period + current open period; invoice finalized, 5,000 BDT credit applied, remainder paid |
| **Nova Retail** | `019446b0-0000-7000-8000-000000000102` | `GROWTH_BDT` | 6 | `ACTIVE` | Historical closed period + current open period; invoice finalized and fully paid |
| **Orbit Logistics** | `019446b0-0000-7000-8000-000000000103` | `STARTER_BDT` | 3 | `TRIALING` | 14-day trial started 2 days ago (ends ~12 days from seeding), usage during trial |
| **Zen Studio** | `019446b0-0000-7000-8000-000000000104` | `GROWTH_BDT` | 4 | `ACTIVE` | Closed-period invoice intentionally left `DRAFT` for live demo of finalize → pay |

### 9.3 Usage, Invoices, Payments & Credits

| Item | Seeded result |
|---|---|
| Usage events | `41` events, all `PROCESSED` (Acme 14, Nova 12, Zen 12, Orbit 3) across all five metrics |
| Aggregations | `DAILY` + `MONTHLY` rows with revisions and source-event traceability (`103` rows on the current demo run) |
| Billing run | `1` `COMPLETED` Spring Batch run; `3` draft invoices created |
| Acme invoice | `INV-2026-000001` — subtotal `24,800.00`, tax `3,720.00`, grand total `28,520.00` BDT; `FINALIZED`; 5,000 BDT credit applied; paid `23,520.00`; payment status `PAID` |
| Nova invoice | `INV-2026-000002` — subtotal `22,800.00`, tax `3,420.00`, grand total `26,220.00` BDT; `FINALIZED`; paid `26,220.00`; payment status `PAID` |
| Zen draft invoice | Draft without an invoice number — subtotal `11,170.00`, tax `1,675.50`, grand total `12,845.50` BDT; left `DRAFT` for you to finalize/pay |
| Credit account (Acme) | Granted `5,000.00` BDT, applied `5,000.00`, available `0.00` BDT; full ledger history |
| Payments | `2` `SUCCEEDED` payments via `MockPaymentProvider` (23,520 + 26,220 BDT) |
| Budgets | Acme 10,000 BDT, Nova 8,000 BDT (`BILLING_PERIOD`, thresholds `50/80/100%`) |
| Budget alerts | `11` alerts total (4 at 50%, 4 at 80%, 3 at 100%), all `PUBLISHED` |
| Notifications | `13` unread notifications (budget alerts / payment events) |
| Webhook endpoint | `https://example.com/meterflow-demo-webhook` (active). Deliveries fail because `example.com` is not a real receiver — this demonstrates retry/failure logging; register your own receiver to see successful HMAC-signed deliveries |
| Pricing simulation | `1` `COMPLETED` scenario: Acme's closed period on `GROWTH_BDT` vs `STARTER_BDT`, tax comparison included |

> Invoice UUIDs, organization UUID, and subscription UUIDs are generated at seed time and appear in the seeder's final summary. Invoice **numbers** are sequential (`INV-<year>-000001`, `...000002`).

### 9.4 Expected Readiness Verification

```bash
docker exec meterflow-postgres psql -U meterflow -d meterflow \
  -c "select count(*) filter (where completion_date is null) as incomplete from event_publication;"
```

After the seeder finishes, incomplete event publications should be `0` and no runaway background loop should be running.

---

## 10. Click-by-Click Walkthrough (Admin Console & Customer Portal)

### Step 1 — Sign In

1. Open http://localhost:8080/login.
2. Enter **Email** `demo@meterflow.dev` and **Password** `MeterFlow#2026!`.
3. Click **Sign in**.

You land in the **Admin Console** (`/admin`) because the demo owner has the `OWNER` role, which is authorized for admin. The left sidebar shows the workspace switcher.

> Click **Switch to Customer Portal** at the top of the sidebar (`/portal`) to access the customer-scoped workspace. From the portal, **Switch to Admin Console** returns you. (Users whose only role is `VIEWER` land in the Customer Portal instead and are denied admin access with a `/forbidden` redirect.)

### Step 2 — Admin Console Tour (sidebar groups)

The Admin sidebar has four groups. Click each item in order to understand the system.

#### Operations

1. **Overview** (`/admin`) — KPI cards and charts summarizing customers, finalized invoices, usage, and revenue by currency; recent operational data.
2. **Customers** (`/admin/customers`) — Lists the four demo customers derived from their subscriptions/invoices, with active subscription counts, invoice counts, payment standing, outstanding amounts, and available credit. Filter by customer UUID or payment standing. Click a customer row (or open its URL directly) to reach the **Customer 360** page:
   - Open `http://localhost:8080/admin/customers/019446b0-0000-7000-8000-000000000101` for **Acme Analytics**.
   - On the 360° page, inspect the header summary, **Current Billing-Period Live Spend Estimate** (with `ESTIMATE (NON-FINAL)` badge), **Payment Standing & Admin Controls**, subscriptions, invoices, credits, and budgets.
   - Click **View in Portal Context** (top-right action button) to open the Customer Portal scoped to this customer.

#### Metering & Catalogue

3. **Metrics** (`/admin/metrics`) — Lists the 5 seeded metrics with code, unit, aggregation type, filters, and version. You can create or edit metrics here (or via API).
4. **Usage Events** (`/admin/usage-events`) — Paginated raw usage events with processing and late-arrival statuses. Use the **Ingest Event** form (visible for billing managers) to submit a single test event, or use the API batch endpoint from Section 11.
5. **Aggregations** (`/admin/aggregations`) — Rolled-up values per customer/metric/window with newest-period filtering and revision info. Click a row/ID to inspect **trace** details (source events, filters, revision history). You can trigger a recomputation from here or the API.
6. **Pricing Plans** (`/admin/pricing-plans`) — Shows `GROWTH_BDT` and `STARTER_BDT`. Click a plan to open its detail page (`/admin/pricing-plans/{planId}`): versions, charge components, validation, publication. Published versions are immutable — clone/create a new draft version to make changes.
7. **Subscriptions** (`/admin/subscriptions`) — Lists Acme (`ACTIVE`), Nova (`ACTIVE`), Orbit (`TRIALING`), and Zen (`ACTIVE`). Open a subscription to inspect period history, create a trial, change plan, pause/resume, or cancel.
8. **Simulator** (`/admin/simulator`) — Shows the seeded **Growth vs Starter** simulation for Acme's finalized invoice. You can create a new simulation by picking a customer + finalized invoice + alternative published plan version and compare original vs simulated totals, tax, and line-level differences. Simulation is read-only and never alters invoices.

#### Billing & Revenue

9. **Billing Runs** (`/admin/billing-runs`) — Shows the completed billing run and its items. The form **Trigger Billing Run** executes a new partitioned Spring Batch run; `autoFinalize` controls whether drafts are immediately finalized. Use an idempotency key when calling the API.
10. **Invoices** (`/admin/invoices`) — Filter by customer UUID or status (`DRAFT`, `FINALIZED`, `VOIDED`). You should see `INV-2026-000001` (Acme, `FINALIZED`), `INV-2026-000002` (Nova, `FINALIZED`), and Zen's unnamed `DRAFT`. The **New Tax Rule** button shows tax rule creation. Open an invoice (`/admin/invoices/{invoiceId}`) to inspect lines, tax lines, payment summary, history, and the full pricing trace. On Zen's draft invoice, click **Finalize Invoice** to assign the next sequential number and freeze it.
11. **Credits & Disputes** (`/admin/credits`) — Inspect Acme's credit account/ledger, grant new credits, view/apply credit notes, open disputes, and approve/finalize correction requests. Credit entries are append-only.
12. **Payments** (`/admin/payments`) — Lists the two succeeded demo payments and their attempts. You can review payment account standing details and resolve flagged payment reviews.
13. **Dunning** (`/admin/dunning`) — Dunning cases and retry schedule (Day 1/3/7). The seeded data has no failed payments, so this page is mostly empty until a payment fails; you can configure mock payment scenarios via the API in dev.

#### Platform

14. **Webhooks** (`/admin/webhooks`) — View registered endpoints, rotate secrets, and inspect deliveries/attempts and failures. Replay deliveries from here or via API.
15. **Reports** (`/admin/reports`) — Reporting summaries and operational breakdowns across the tenant.
16. **Settings** (`/admin/settings`) — Organization settings, memberships/roles, and platform configuration available to the current user.

### Step 3 — Customer Portal Tour

Use **Switch to Customer Portal** in the sidebar, or open http://localhost:8080/portal. To view a specific customer's portal as the demo owner, either:

- From Admin: **Customers** → customer 360 page → **View in Portal Context**, or
- Directly open `/portal?customerId=<uuid>` (the UI stores the active customer in session context).

The portal sidebar contains:

1. **Overview** (`/portal`) — Customer-scoped summary: plan/status, current period, live spend snapshot, invoices, budgets, and notifications.
2. **Usage** (`/portal/usage`) — Usage series and metric breakdown charts for the selected customer, based on aggregations with traceable revisions.
3. **Live Spend** (`/portal/spend`) — Current-period estimate with `ESTIMATE` badge, recurring/usage/package charges, minimum commitment impact, proration, tax estimate, credit offset, amount due, metric breakdown, and historical snapshots. Click **Recalculate Live Estimate** to force a refresh (rate-limited). Seeded current-period estimates at the time of writing: Acme ~11,960 BDT, Nova ~7,567 BDT, Zen ~5,750 BDT, Orbit ~989 BDT (values are recomputed from the current period's dates/usage and may drift slightly).
4. **Budgets & Alerts** (`/portal/budgets`) — Lists budgets with consumption progress and triggered threshold alerts. Click **Create Budget** to configure a new spend guardrail (alerts fire at 50%, 80%, 100%).
5. **Subscriptions** (`/portal/subscriptions`) — Subscription details, periods, trial, and lifecycle actions available to the customer role.
6. **Invoices** (`/portal/invoices`) — Customer's invoices with status filter. Open an invoice (`/portal/invoices/{invoiceId}`) for line items, tax lines, credit applications, payment status, and trace.
   - Open **Zen Studio**'s portal to see its `DRAFT` invoice; once finalization is allowed/shown in context, finalize it or use the Admin invoice page, then click **Pay Balance** on the invoice detail page to collect payment through the mock provider.
   - Open **Acme**'s portal invoice to see a finalized, credit-reduced, paid invoice (net `23,520.00` after `5,000.00` credit).
7. **Payments** (`/portal/payments`) — Payment history for the customer, including active dunning notices if any.
8. **Credits** (`/portal/credits`) — Credit balances, grants, ledger entries, expirations, and applications.
9. **Webhooks** (`/portal/webhooks`) — Customer-scoped webhook endpoints and deliveries (the seeded endpoint is org-level demo; customer-scoped endpoints can be managed here).
10. **Notifications** (`/portal/notifications`) — Budget and payment notifications; mark them read.
11. **Account Settings** (`/portal/settings`) — Profile/account preferences visible to the customer.

> The **Alerts** bell in the top bar links to `/portal/notifications` and shows the unread count badge.

### Step 4 — Suggested 10-Minute Demo Script

1. **Login** at `/login` with the demo credentials.
2. **Portal Overview** → click **Live Spend** → show the estimate breakdown and click **Recalculate Live Estimate**.
3. Click **Budgets & Alerts** → show the 50/80/100% alerts → click **Notifications** → show unread alerts.
4. Click **Invoices** → open Acme's `INV-2026-000001` → show credit application and paid status.
5. **Switch to Admin Console** → **Invoices** → open Zen's `DRAFT` invoice → click **Finalize Invoice** → copy its invoice UUID.
6. Open Zen in the **Customer Portal** context (or `/portal?customerId=019446b0-0000-7000-8000-000000000104`), open the invoice, and click **Pay Balance** to settle it.
7. Back in Admin → **Billing Runs** → show the completed batch run → **Simulator** → show Growth vs Starter simulation for Acme and/or create a new comparison.
8. Admin → **Customers** → Acme 360 page → show live spend, standing, credits, subscriptions → **View in Portal Context**.
9. Admin → **Usage Events** / **Aggregations** → show processed events and aggregation trace/revisions.
10. Admin → **Metrics** and **Pricing Plans** → show metric types and immutable published plan versions.

---

## 11. REST API Walkthrough with curl

Base URL: `http://localhost:8080`. All errors return RFC 9457 `application/problem+json`. Tenant-scoped endpoints require `Authorization: Bearer <accessToken>` plus `X-Organization-Id: <orgId>` (when not derivable from actor context). State-changing operations accept `Idempotency-Key`.

Interactive docs are available at http://localhost:8080/swagger-ui.html in the `dev`/`local` profiles.

### 11.1 Login and capture tokens

```bash
TOKEN=$(curl -sS -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"demo@meterflow.dev","password":"MeterFlow#2026!"}' \
  | python3 -c "import sys,json; print(json.load(sys.stdin)['tokens']['accessToken'])")

ORG_ID=$(curl -sS http://localhost:8080/api/v1/organizations \
  -H "Authorization: Bearer $TOKEN" \
  | python3 -c "import sys,json; print(json.load(sys.stdin)['content'][0]['id'])")

echo "ORG_ID=$ORG_ID"
```

Registering a new organization owner (alternative to the demo user):

```bash
curl -sS -X POST http://localhost:8080/api/v1/auth/register \
  -H 'Content-Type: application/json' \
  -d '{
    "firstName":"Demo",
    "lastName":"Owner",
    "email":"owner@example.test",
    "password":"DemoStrong#2026",
    "organizationName":"Example Labs",
    "organizationSlug":"example-labs"
  }'
```

### 11.2 List seeded resources

```bash
AUTH=(-H "Authorization: Bearer $TOKEN" -H "X-Organization-Id: $ORG_ID")

curl -sS "http://localhost:8080/api/v1/metrics" "${AUTH[@]}" | python3 -m json.tool
curl -sS "http://localhost:8080/api/v1/pricing-plans" "${AUTH[@]}" | python3 -m json.tool
curl -sS "http://localhost:8080/api/v1/subscriptions?page=0&size=20" "${AUTH[@]}" | python3 -m json.tool
curl -sS "http://localhost:8080/api/v1/invoices?page=0&size=20" "${AUTH[@]}" | python3 -m json.tool
curl -sS "http://localhost:8080/api/v1/usage/aggregations?page=0&size=5" "${AUTH[@]}" | python3 -m json.tool
```

### 11.3 Ingest a usage batch (idempotent)

```bash
BATCH='{
  "events": [
    {
      "customerId": "019446b0-0000-7000-8000-000000000101",
      "metricCode": "API_CALLS",
      "quantity": 120,
      "timestamp": "2026-12-15T09:00:00Z",
      "idempotencyKey": "readme-demo-evt-001",
      "properties": {"region": "ap-south-1"}
    }
  ]
}'

curl -sS -X POST http://localhost:8080/api/v1/usage/events/batch \
  "${AUTH[@]}" -H 'Content-Type: application/json' -d "$BATCH" | python3 -m json.tool
```

- First submission returns `ACCEPTED` (HTTP `202`) and queues an outbox batch; the relay/aggregation worker updates aggregates within a few seconds.
- Replaying the identical request is ignored as a duplicate (`DUPLICATE`).
- Reusing the same `idempotencyKey` with a changed payload is reported as `CONFLICT` (HTTP `207 Multi-Status` when mixed with other results).

### 11.4 Trigger a billing run and inspect invoices

```bash
curl -sS -X POST http://localhost:8080/api/v1/billing-runs \
  "${AUTH[@]}" -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: readme-billing-run-001' \
  -d '{"autoFinalize": false}' | python3 -m json.tool
```

- Inspect the invoice trace (lines, tax lines, pricing calculation trace, summary):

```bash
INVOICE_ID=$(curl -sS "http://localhost:8080/api/v1/invoices?page=0&size=20" "${AUTH[@]}" \
  | python3 -c "import sys,json; data=json.load(sys.stdin)['content']; print(next(i['id'] for i in data if i.get('invoiceNumber')=='INV-2026-000001'))")

curl -sS "http://localhost:8080/api/v1/invoices/$INVOICE_ID/trace" "${AUTH[@]}" | python3 -m json.tool
```

- Finalize a draft invoice:

```bash
DRAFT_ID=01a275e8-f186-7ccd-b985-e9a1b303fe9c   # replace with Zen's current draft invoice UUID

curl -sS -X POST "http://localhost:8080/api/v1/invoices/$DRAFT_ID/finalize" \
  "${AUTH[@]}" -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: readme-finalize-zen-001' -d '{}' | python3 -m json.tool
```

### 11.5 Pay a finalized invoice

```bash
curl -sS -X POST "http://localhost:8080/api/v1/invoices/$DRAFT_ID/pay" \
  "${AUTH[@]}" -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: readme-pay-zen-001' -d '{}' | python3 -m json.tool
```

### 11.6 Live spend, budgets, credits & simulation

```bash
ACME=019446b0-0000-7000-8000-000000000101

# Live spend estimate for Acme's current period
curl -sS "http://localhost:8080/api/v1/customers/$ACME/live-spend" "${AUTH[@]}" | python3 -m json.tool

# Force refresh (rate-limited)
curl -sS -X POST "http://localhost:8080/api/v1/customer/spend/refresh" \
  "${AUTH[@]}" -H 'Content-Type: application/json' -d '{}' | python3 -m json.tool

# Budgets and threshold alerts
curl -sS "http://localhost:8080/api/v1/customer/budgets" "${AUTH[@]}" | python3 -m json.tool
curl -sS "http://localhost:8080/api/v1/customer/alerts" "${AUTH[@]}" | python3 -m json.tool

# Acme credit balance & ledger
curl -sS "http://localhost:8080/api/v1/customers/$ACME/credits" "${AUTH[@]}" | python3 -m json.tool

# Seeded pricing simulation
curl -sS "http://localhost:8080/api/v1/admin/pricing-simulations?page=0&size=10" "${AUTH[@]}" | python3 -m json.tool
```

### 11.7 Actuator

```bash
curl -fsS http://localhost:8080/actuator/health/readiness
# With a valid Bearer token, /actuator exposes health, info, metrics, prometheus in dev
curl -sS http://localhost:8080/actuator/health -H "Authorization: Bearer $TOKEN"
```

---

## 12. Configuration Reference

Spring profile defaults to `local`; Docker Compose sets `SPRING_PROFILES_ACTIVE=dev`. Never commit `.env` (it is git-ignored).

| Variable | Default (`.env.example`) | Purpose |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `dev` | `dev` enables Swagger UI and dev-only conveniences; `prod` disables Swagger and enforces production secrets. |
| `SERVER_PORT` | `8080` | Host/container HTTP port. |
| `DB_HOST` / `DB_PORT` | `postgres` / `5432` | PostgreSQL address from inside the Compose network. |
| `DB_HOST_PORT` | `15432` | Host port mapped to PostgreSQL `5432`. |
| `DB_NAME` / `DB_USERNAME` / `DB_PASSWORD` | `meterflow` / `meterflow` / `meterflow-dev-change-me` | Database credentials used by both Postgres and the app. |
| `DB_POOL_MAX_SIZE` / `DB_POOL_MIN_IDLE` | `30` / `5` | HikariCP pool sizing. |
| `REDIS_HOST` / `REDIS_PORT` | `redis` / `6379` | Redis address inside Compose. |
| `REDIS_HOST_PORT` | `16379` | Host port mapped to Redis `6379`. |
| `REDIS_TIMEOUT` | `2s` | Redis command timeout. |
| `METERFLOW_REDIS_ENABLED` | `true` | Toggle Redis caching/rate limiting. |
| `METERFLOW_LIVESPEND_INLINE_EVENT_REFRESH_ENABLED` | `false` | Demo/local Compose default: background worker refreshes live spend every 5s instead of inline refresh during usage bursts. |
| `METERFLOW_PAYMENTS_AUTO_COLLECT_ON_FINALIZATION` | `false` | Demo/local Compose default: finalized invoices wait for explicit payment, so you can inspect `FINALIZED` invoices before paying. |
| `METERFLOW_ASYNC_CORE_POOL_SIZE` | `8` | Bounded default async executor core threads (Modulith listeners, `@Async`). |
| `METERFLOW_ASYNC_MAX_POOL_SIZE` | `16` | Max async threads; keep below DB pool size. |
| `METERFLOW_ASYNC_QUEUE_CAPACITY` | `2000` | Async queue capacity; caller-runs backpressure when full. |
| `JAVA_OPTS` | `-Xms256m -Xmx1280m -Duser.timezone=UTC` | JVM heap/timezone settings (Compose). Dockerfile default uses proportional container memory sizing. |

### Production profile (`SPRING_PROFILES_ACTIVE=prod`) mandatory variables

- `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`
- `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`
- `METERFLOW_JWT_SECRET` (at least 32 bytes)
- `METERFLOW_WEBHOOK_ENCRYPTION_KEY` (32-byte AES-256-GCM key)
- `METERFLOW_CORS_ALLOWED_ORIGINS` (strict allowlist)
- Optional: `METERFLOW_JWT_ISSUER`, `METERFLOW_JWT_AUDIENCE`

In `prod`, Swagger is disabled, webhooks require HTTPS and reject private/redirect targets, and the app fails closed if required secrets/security settings are missing (verified by `ProdSecurityProfileIT`).

### Selected built-in defaults (`application.yml`)

| Setting | Default |
|---|---|
| Ingestion max batch / payload | `1,000` events / `2 MiB`; max 32 properties per event |
| Late grace window / max event age | `PT72H` / `P180D` |
| Outbox relay | every `500ms`, batch `50`, max retries `5` |
| Aggregation granularities | `DAILY`, `MONTHLY`; catch-up every `2s` |
| Subscription scheduler | every `5s`, batch `50` |
| Billing batch | chunk `50`, `8` partitions, `4` workers, due days `14`, prefix `INV` |
| Live spend | cache TTL `PT60S`, refresh every `5s`, manual refresh 12/min |
| Dunning retries | Day `1`, `3`, `7` |
| Webhook delivery | max `7` attempts, backoff `60s…86400s`, signature tolerance `PT5M` |
| JWT access / refresh TTL | `PT15M` / `P7D` |

---

## 13. Financial Correctness Guarantees

- **No floating point in business math.** ArchUnit rejects `float`/`double` fields in domain modules. Calculations use `DECIMAL128` intermediates with a single `HALF_EVEN` round to scale `2` at defined boundaries; PostgreSQL stores exact `NUMERIC` columns.
- **Immutable pricing versions.** `PUBLISHED` plan versions reject edits with `409 Conflict`; historical invoices and simulations reference the exact version used.
- **Idempotency everywhere.** Ingestion keys + SHA-256 payload hash, idempotency keys on subscription/billing/payment/credit operations, and advisory locks in aggregation prevent double counting and double charges.
- **Traceability.** Aggregations keep revisions (`INITIAL_INGESTION`, `INCREMENTAL_UPDATE`, `LATE_EVENT_CORRECTION`, `RECOMPUTATION`, `RECONCILIATION_CORRECTION`) and source-event contribution records. Invoice lines link back to aggregation IDs and revisions; `/invoices/{id}/trace` returns the full breakdown.
- **Append-only financial records.** Credit ledger entries are immutable; finalized invoices and tax snapshots are protected by database triggers (`V7`/`V8`).
- **Exact late-arrival rules.** Events within `PT72H` of period close are applied with revision increments (and may create late-event adjustments for finalized invoices); events beyond the grace window are quarantined as `EXPIRED_BEYOND_GRACE` without outbox emission.
- **No recomputation feedback loops.** Recomputations that produce identical state return the existing revision without publishing a new `UsageAggregatedEvent`; event delivery is idempotent per processing status.

See [Financial Correctness & Invariants](docs/final/financial-correctness-and-invariants.md) for the complete invariant catalogue.

---

## 14. Testing & Build Commands

```bash
# Fast unit, slice, Spring Modulith, ArchUnit, and in-JVM benchmark checks (no Docker required)
./mvnw -B test

# Compile only
./mvnw -B -DskipTests compile

# Package executable jar
./mvnw -B -DskipTests package

# Run a single Testcontainers integration test (requires Docker daemon)
./mvnw -B -Dtest=Phase12UiAndReportingIT test

# Full lifecycle: unit tests + Testcontainers *IT integration suites (requires Docker)
./mvnw -B verify

# Docker image build only
docker compose build meterflow-app
```

Relevant integration suites include `Phase3MeteringAndIngestionIT`, `Phase4AggregationEngineIT`, `Phase5PricingEngineIT`, `Phase7BillingEngineIT`, `Phase8CreditsEngineIT`, `Phase9LiveSpendEngineIT`, `Phase10PaymentsAndDunningEngineIT`, `Phase11WebhooksAndSimulationEngineIT`, and `Phase12UiAndReportingIT`.

Test inventory and latest verified evidence (including candid status of large-scale load runs) are maintained in [Testing & Quality Assurance](docs/final/testing-and-quality-assurance.md).

---

## 15. Project Structure

```text
MeterFlow/
├── compose.yaml                  # Docker Compose: Postgres, Redis, MeterFlow app
├── Dockerfile                    # Multi-stage Eclipse Temurin 21 JDK → JRE build
├── .env.example                  # Environment template (copy to .env)
├── pom.xml / mvnw                # Maven build and wrapper
├── README.md                     # This guide
├── scripts/
│   ├── demo-data/seed_demo_data.py   # API-based idempotent demo seeder
│   ├── performance/              # k6 load test scripts
│   └── verify-all.sh
├── docs/
│   ├── adr/                      # Architecture Decision Records
│   ├── architecture/             # Module dependency documentation
│   ├── requirements/             # FR / QA / constraint specifications
│   ├── database/                 # Schema and migration docs
│   ├── security/ quality/ ...    # Supporting engineering docs
│   ├── implementation/           # Phase implementation notes & UI reports
│   └── final/                    # Consolidated final report, API guide, defence suite
├── src/main/java/com/meterflow/
│   ├── identity/ customer/       # Auth, organizations, RBAC
│   ├── metering/                 # Metrics, ingestion, outbox, aggregation
│   ├── catalogue/ subscription/  # Pricing plans & subscriptions
│   ├── invoicing/ credits/       # Batching, invoices, tax, credits, disputes
│   ├── livespend/                # Live spend, budgets, alerts
│   ├── payments/ notification/   # Payments, dunning, notifications
│   ├── webhook/ simulation/      # Webhooks & pricing simulator
│   ├── reporting/                # Admin console & portal MVC/queries
│   └── shared/                   # Security, outbox, errors, observability, async
├── src/main/resources/
│   ├── application*.yml          # Profiles: local, dev, prod, test
│   ├── db/migration/V1..V12__*.sql   # Flyway schema
│   ├── templates/                # Thymeleaf admin/portal/auth pages
│   └── static/                   # CSS, JS pages/core/components
└── src/test/java/com/meterflow/  # Unit, slice, architecture, and *IT suites
```

Each module follows a lightweight hexagonal structure: `api` (public contracts/controllers/DTOs), `application` (use cases/services), `domain` (entities/value objects/domain services), and `infrastructure` (JPA/JDBC persistence).

---

## 16. Documentation Index

| Document | What it covers |
|---|---|
| [Final Documentation Index](docs/final/README.md) | Entry point to all final project docs and the 15-minute defence suite. |
| [Final Project Report](docs/final/MeterFlow-Final-Project-Report.md) | Formal engineering report: requirements, architecture, schema, modules, traceability. |
| [API & Demonstration Guide](docs/final/api-and-demonstration-guide.md) | All REST API groups and demonstration flows. |
| [Installation & Deployment](docs/final/installation-and-deployment.md) | Prerequisites, environment configuration, Compose and Maven instructions. |
| [Financial Correctness & Invariants](docs/final/financial-correctness-and-invariants.md) | Precision, idempotency, immutability, parity verification. |
| [Security & Reliability](docs/final/security-and-reliability.md) | Auth model, RBAC, tenant isolation, webhook security, recovery. |
| [Testing & Quality Assurance](docs/final/testing-and-quality-assurance.md) | Test pyramid, verified results, QA scope disclosure. |
| [Design Patterns & ADRs](docs/final/design-patterns-and-architecture-decisions.md) | Patterns used in code and consolidated architecture decisions. |
| [Limitations & Future Work](docs/final/limitations-and-future-work.md) | Known gaps, mocked integrations, roadmap. |
| [Defence Preparation](docs/final/defence-preparation/presentation-outline.md) | Slides, speaker script, live demo script, viva question bank. |
| [Module Dependencies](docs/architecture/module-dependencies.md) | Detailed inter-module dependency map. |

---

## 17. Troubleshooting & FAQ

**Port already in use**
- If `5432` or `6379` is occupied locally, keep the defaults `DB_HOST_PORT=15432` and `REDIS_HOST_PORT=16379` in `.env`; only the host mapping changes. For port `8080`, set `SERVER_PORT` in `.env`.

**App not ready / container restarting**
- Check logs: `docker compose logs --tail=200 meterflow-app`.
- Ensure Postgres and Redis are healthy: `docker compose ps`.
- Readiness needs DB + Redis: `curl -sS http://localhost:8080/actuator/health/readiness`.
- On an 8 GB machine, keep Compose memory limits and reduce `JAVA_OPTS` heap if needed (e.g. `-Xms128m -Xmx768m`).

**Seeder fails midway**
- Re-running is safe and idempotent: it skips already-seeded usage/subscriptions/credit and reuses existing invoices. Wait for readiness before re-running.
- If a previous run left the tenant in an unexpected state, reset: `docker compose down -v && docker compose up -d`, wait for readiness, then seed again.

**Seeder seems slow on first run**
- Normal: it waits for the subscription scheduler to roll over historical periods and for aggregation listeners to drain (~1–2 minutes total).

**Webhook deliveries show `FAILED_PERMANENTLY`**
- The seeded endpoint points to `https://example.com/meterflow-demo-webhook`, which does not accept deliveries. That is expected and intentionally demonstrates failure/retry tracking. In `dev`, private targets are allowed, so you can register a local HTTPS/HTTP receiver (or use a webhook testing service) on `/portal/webhooks` or `/admin/webhooks` to see successful HMAC-signed deliveries. In `prod`, HTTPS is required and private targets are blocked.

**Demo invoice stays `FINALIZED` after finalization**
- Compose disables auto-collect (`METERFLOW_PAYMENTS_AUTO_COLLECT_ON_FINALIZATION=false`) so you can inspect finalized invoices before paying. Pay from `/portal/invoices/{id}` → **Pay Balance**, or via `POST /api/v1/invoices/{invoiceId}/pay`.

**Live spend looks slightly stale or not updating immediately**
- Compose disables inline refresh (`METERFLOW_LIVESPEND_INLINE_EVENT_REFRESH_ENABLED=false`); the background worker refreshes estimates every 5 seconds, and you can click **Recalculate Live Estimate** on `/portal/spend`. Responses include `freshnessStatus` and `cacheHit`.

**Invalid CSRF or 403 when calling APIs**
- Browser sessions use CSRF protection. API clients should use `Authorization: Bearer <token>`; the API CSRF filter is skipped for stateless bearer/API-key requests. Don't reuse browser cookies for curl API calls.

**Swagger UI returns 404**
- Swagger is enabled only in `dev` and `local` profiles. Compose defaults to `SPRING_PROFILES_ACTIVE=dev`; the `prod` profile intentionally disables it.

---

Made with Java 21, Spring Boot, and PostgreSQL. For a guided architecture walkthrough, start with [docs/final/README.md](docs/final/README.md).
