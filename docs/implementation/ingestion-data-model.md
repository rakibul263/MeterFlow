# Metering & Outbox Data Model (Phase 3)

Implemented in [V3__init_metering_and_outbox.sql](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/db/migration/V3__init_metering_and_outbox.sql).

## 1. Entity-Relationship Diagram

```mermaid
erDiagram
    metric_definitions ||--o{ metric_filters : "defines predicates"
    metric_definitions ||--o{ usage_events : "referenced by"
    metric_definitions {
        uuid id PK
        uuid organization_id
        varchar code
        varchar source_metric_code
        varchar name
        varchar unit
        varchar aggregation_type
        varchar event_property
        varchar event_property_type
        varchar status
        boolean active
        jsonb metadata
        bigint version
        timestamptz created_at
        timestamptz updated_at
    }
    metric_filters {
        uuid id PK
        uuid metric_definition_id FK
        varchar property_name
        varchar property_type
        varchar operator
        jsonb filter_value
        timestamptz created_at
    }
    usage_event_batches {
        uuid id PK
        uuid organization_id
        uuid actor_user_id
        integer received_count
        integer accepted_count
        integer duplicate_count
        integer conflict_count
        integer rejected_count
        varchar status
        varchar correlation_id
        timestamptz created_at
    }
    usage_events {
        uuid id PK
        uuid organization_id
        uuid customer_id
        uuid metric_id FK
        varchar metric_code_snapshot
        uuid batch_id
        numeric quantity
        timestamptz event_timestamp
        timestamptz ingested_at
        varchar idempotency_key
        varchar payload_hash
        jsonb properties
        varchar ingestion_status
        varchar late_arrival_status
        varchar processing_status
        integer schema_version
        timestamptz created_at
    }
    outbox_events {
        uuid id PK
        varchar aggregate_type
        uuid aggregate_id
        varchar event_type
        jsonb payload
        varchar correlation_id
        varchar status
        integer retry_count
        timestamptz next_attempt_at
        timestamptz created_at
        timestamptz published_at
    }
```

---

## 2. Constraints & Numeric Precision

- **`usage_events.quantity`**: `NUMERIC(24,6) NOT NULL` with `CHECK (quantity >= 0)`. Supports up to 18 integer digits and 6 decimal places without floating-point approximation or silent rounding.
- **Unique Constraints**:
  - `uq_metric_definitions_org_code UNIQUE (organization_id, code)`
  - `uq_usage_events_org_idempotency UNIQUE (organization_id, idempotency_key)`
- **Referential Protection**: `fk_usage_events_metric FOREIGN KEY (metric_id) REFERENCES metric_definitions (id)` blocks hard deletion of referenced metrics in PostgreSQL while [MetricCatalogueService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/MetricCatalogueService.java) uses status archival (`ARCHIVED`).

---

## 3. Indexing & Hot-Write Optimization

- **`usage_events`** avoids expensive GIN indexing on `properties JSONB` during ingestion, maintaining only:
  - `pk_usage_events (id)` (time-ordered UUIDv7 for append-only B-tree locality)
  - `uq_usage_events_org_idempotency (organization_id, idempotency_key)` (deduplication)
  - `idx_usage_events_org_customer_metric_ts (organization_id, customer_id, metric_code_snapshot, event_timestamp DESC)` (tenant traceability drilldown)
  - Partial `idx_usage_events_pending (ingested_at) WHERE processing_status = 'PENDING'`
  - Partial `idx_usage_events_late_adj (organization_id, customer_id, event_timestamp) WHERE processing_status IN ('LATE_ADJUSTMENT', 'EXPIRED_BEYOND_GRACE')`
- **`outbox_events`** keeps `idx_outbox_pending (next_attempt_at, id) WHERE status = 'PENDING'` minimal so `FOR UPDATE SKIP LOCKED` claims avoid scanning historical `PUBLISHED` rows.
