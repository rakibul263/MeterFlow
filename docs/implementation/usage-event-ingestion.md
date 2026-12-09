# Usage Event Ingestion Architecture & API Guide (Phase 3)

## 1. Ingestion Endpoints

### `POST /api/v1/usage/events/batch` (Alias: `/api/v1/usage-events/batch`)
- **Authorization**: Requires valid Bearer JWT + active membership with `OrganizationPermission.API_INTEGRATION_MANAGE` (`OWNER`, `DEVELOPER`) in resolved organization (`X-Organization-Id` or unambiguous sole active organization).
- **Content-Type**: Strictly `application/json` (non-JSON returns `415 UNSUPPORTED_MEDIA_TYPE`).
- **Payload Size Guard**: Enforces `meterflow.ingestion.max-payload-bytes` (`2,097,152` bytes / 2 MiB); oversized payloads fail with `413 PAYLOAD_TOO_LARGE`.
- **Batch Size Limit**: Hard bound `1..1,000` events (`@Size(min = 1, max = 1000)`); empty or `>= 1,001`-event payloads fail whole-request validation with `400 VALIDATION_FAILED`.

### `GET /api/v1/usage/events`
- **Authorization**: Requires `OrganizationPermission.ORG_READ`.
- **Query Params**: Optional `customerId` filter, `page` (`>= 0`), `size` (`1..100`).

---

## 2. Batch Processing Pipeline (`BatchIngestionService`)

```mermaid
sequenceDiagram
    participant C as Client
    participant Ctrl as UsageIngestionController
    participant Svc as BatchIngestionService
    participant DB as PostgreSQL
    participant Outbox as JdbcOutboxService

    C->>Ctrl: POST /api/v1/usage/events/batch (1..1000 events)
    Ctrl->>Ctrl: Enforce Content-Type & maxPayloadBytes (<= 2 MiB)
    Ctrl->>Svc: ingestBatch(orgHeader, request)
    Svc->>Svc: Resolve & authorize tenant (API_INTEGRATION_MANAGE)
    Svc->>Svc: Pass 1: Validate syntax, quantity NUMERIC(24,6), ISO UTC timestamp, properties
    Svc->>DB: Pass 2: 1 batched SELECT metric_definitions WHERE org_id=? AND code IN (...)
    Svc->>Svc: Validate active metric compatibility, classify late arrival, compute SHA-256 payloadHash
    Svc->>DB: Pass 3: 1 UNNEST INSERT INTO usage_events ON CONFLICT DO NOTHING RETURNING id, idempotency_key
    opt Conflicted keys exist
        Svc->>DB: 1 batched SELECT id, idempotency_key, payload_hash WHERE idempotency_key = ANY(...)
    end
    Svc->>DB: Save UsageEventBatch audit summary
    Svc->>Outbox: Batch-insert chunked (<= 250 refs) PENDING rows into outbox_events
    Svc-->>Ctrl: BatchIngestionResponse (ordered per-item results)
    Ctrl-->>C: 202 Accepted (all accepted/duplicate) or 207 Multi-Status (any rejected/conflict)
```

---

## 3. Validation & Precision Rules

### Quantity (`BigDecimal`)
- Rejects `null`, negative quantities (`< 0`), `> 6` decimal places (no silent rounding), and integer precision exceeding `18` digits (`NUMERIC(24,6)`).
- Never uses `float` or `double` fields in `metering` domain or persistence layers (verified by ArchUnit).

### Timestamps
- Requires ISO-8601 format with explicit offset (`Z` or `±HH:MM`) parsed via `OffsetDateTime.parse(...).toInstant()`.
- Normalizes to UTC and truncates to microseconds (`ChronoUnit.MICROS`) matching PostgreSQL `TIMESTAMPTZ`.
- Preserves original `event_timestamp` distinctly from server-recorded `ingested_at`.

### Partial Acceptance Policy
- **Whole-batch rejections (`4xx`)**: Missing auth (`401`), unauthorized org/role (`403`), wrong `Content-Type` (`415`), > 2 MiB (`413`), malformed JSON (`400 MALFORMED_REQUEST_BODY`), `< 1` or `> 1,000` events (`400 VALIDATION_FAILED`).
- **Item-level partial acceptance (`207 Multi-Status`)**: Syntactically valid JSON batch with invalid individual items (missing `idempotencyKey`, negative/high-scale `quantity`, invalid `timestamp` string, missing/archived metric, missing `UNIQUE_COUNT` property, `IDEMPOTENCY_CONFLICT`) commits valid siblings safely and returns per-item outcomes in original request order (`ACCEPTED`, `DUPLICATE`, `CONFLICT`, `REJECTED`).
- Batch summary `status` reports `ACCEPTED`, `PARTIALLY_ACCEPTED`, or `REJECTED`.

---

## 4. Ingestion Observability (`IngestionMetrics`)

Registered in Micrometer using bounded low-cardinality tags only (never customer UUID, metric code, or idempotency key):

- Counters: `meterflow.ingestion.requests{status}`, `meterflow.ingestion.events.received`, `meterflow.ingestion.events.accepted{late_status}`, `meterflow.ingestion.events.duplicates`, `meterflow.ingestion.events.conflicts`, `meterflow.ingestion.events.rejected`.
- Timers: `meterflow.ingestion.batch.duration`, `meterflow.ingestion.persistence.duration`.
- Gauge: `meterflow.ingestion.outbox.pending`.
