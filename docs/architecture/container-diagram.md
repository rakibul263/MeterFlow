# C4 Container Diagram

This diagram illustrates the runtime containers deployed in MeterFlow's Docker Compose topology alongside the **logical internal execution engines** running inside the Spring Boot Modular Monolith container.

> **Architectural Clarification**: MeterFlow is **not** a microservices architecture. All 12 Spring Modulith business modules, the Outbox Processing workers, Spring Batch Partitioned Workers, and the Webhook/Dunning Workers execute inside **one Spring Boot JVM container (`meterflow-app`)**. PostgreSQL and Redis are the only separate stateful infrastructure containers.

```mermaid
flowchart TB
    BROWSER["Web Browser<br/>(Thymeleaf + Chart.js + JS)<br/>Admin Console and Customer Portal"]
    EXT_APPS["External Usage Apps<br/>(HTTP Clients)"]
    MOCK_PSP["Mock Payment Provider<br/>(Simulated PSP Endpoint / Adapter)"]
    CUST_WH["Customer Webhook Endpoints<br/>(External HTTPS Receivers)"]

    subgraph DOCKER["Docker Compose Runtime Boundary (8 GB Laptop Envelope)"]
        subgraph APP["meterflow-app Container (Spring Boot 4.x / Java 21 JVM - max ~2 GB)"]
            direction TB
            WEB_API["Spring Web MVC + Spring Security<br/>REST API (/api/v1/**) & Thymeleaf UI<br/>(Handles Auth, Validation, Ingestion, Portal, Admin)"]
            MODULITH["12 Acyclic Spring Modulith Modules<br/>(identity, customer, metering, catalogue, subscription,<br/>invoicing, payments, notification, webhook, simulation, reporting, shared)"]
            OUTBOX_WORKER["Outbox & Event Workers<br/>(Async Usage Aggregation + @ApplicationModuleListener<br/>via Bounded Executor + SKIP LOCKED)"]
            BATCH_ENGINE["Spring Batch Billing Engine<br/>(Partitioned Job + Chunk Workers<br/>for 10k-Customer Invoicing)"]
            WEBHOOK_DUNNING["Scheduled / Async Dispatch Workers<br/>(Webhook HTTP Delivery Worker + Day 1/3/7 Dunning Poller)"]

            WEB_API --> MODULITH
            MODULITH --> OUTBOX_WORKER
            MODULITH --> BATCH_ENGINE
            MODULITH --> WEBHOOK_DUNNING
        end

        POSTGRES[("PostgreSQL Container (max ~1 GB)<br/>Financial Source of Truth,<br/>Usage Events, Aggregations, Outbox,<br/>Spring Batch Metadata, Flyway Schema")]
        REDIS[("Redis Container (max 256 MB)<br/>Live Spend Estimate Cache,<br/>Hot Customer/Metric Lookups,<br/>API Rate-Limit Counters")]
    end

    BROWSER -- "HTTPS / Form + Session + CSRF" --> WEB_API
    EXT_APPS -- "HTTPS REST + API Key / JWT" --> WEB_API

    MODULITH -- "JDBC / HikariCP (max 30 conns)" --> POSTGRES
    OUTBOX_WORKER -- "JDBC SKIP LOCKED + Batch Updates" --> POSTGRES
    BATCH_ENGINE -- "JDBC Chunk Transactions + BATCH_* State" --> POSTGRES
    WEBHOOK_DUNNING -- "JDBC Poll & Attempt Logs" --> POSTGRES

    MODULITH -- "Lettuce / Spring Cache (Read/Write-Through)" --> REDIS
    OUTBOX_WORKER -- "Live Spend Snapshot Refresh" --> REDIS

    WEBHOOK_DUNNING -- "Charge Simulation" --> MOCK_PSP
    WEBHOOK_DUNNING -- "HTTPS POST + HMAC-SHA256" --> CUST_WH
```

## Deployed Containers vs Logical Internal Components

| Element | Runtime Type | Resource Budget (8 GB Laptop Target) | Role |
|---|---|---|---|
| **Browser** | Client User Agent | Client host | Renders Thymeleaf server views, Chart.js live spend charts, and admin consoles. |
| **meterflow-app** | Docker Container (Java 21 JVM) | `2,048 MB` limit (`-Xmx1280m`) | Hosts Web MVC, Security, all 12 Spring Modulith domain modules, Outbox workers, Spring Batch engine, and Webhook/Dunning workers. |
| **Outbox Processing & Async Workers** | Logical thread pool inside `meterflow-app` | Bounded thread pool (e.g., 4–6 workers) | Polls `outbox_events` (`SKIP LOCKED`) and Spring Modulith `event_publication` to process usage batches and async domain events. |
| **Spring Batch Engine** | Logical batch runtime inside `meterflow-app` | 4–8 partitioned worker threads | Executes restartable chunked billing jobs (`chunkSize = 50` initial assumption) over pre-aggregated customer usage. |
| **Webhook & Dunning Workers** | Logical scheduled/async workers inside `meterflow-app` | Bounded pool (non-blocking DB release during HTTP I/O) | Executes Day 1/3/7 payment retries and outbound signed webhook HTTP requests with exponential backoff. |
| **PostgreSQL** | Docker Container | `1,024 MB` limit (`max_connections = 100`) | Authoritative relational ledger, unique idempotency/invoice/credit constraints, outbox queue, and Spring Batch checkpoints. |
| **Redis** | Docker Container | `256 MB` limit (`maxmemory 192mb`) | Non-authoritative speed layer for `< 5 ms` live spend reads, hot metric/customer metadata cache, and ingestion rate limiting. |
