# Usage Aggregation Engine Architecture (Phase 4)

## 1. Domain Model Overview

```mermaid
erDiagram
    metric_definitions ||--o{ usage_aggregations : "defines rules"
    usage_aggregations ||--o{ usage_aggregation_distinct_values : "stores exact distinct keys"
    usage_aggregations ||--o{ aggregation_event_processing : "claims idempotently & traces"
    usage_aggregations ||--o{ aggregation_revisions : "records revision history"
    usage_events ||--o{ aggregation_event_processing : "sourced by"
    aggregation_runs ||--o{ aggregation_revisions : "audits recomputations"
```

---

## 2. End-to-End Processing Flow

```mermaid
flowchart TB
    Outbox["UsageOutboxRelay (UsageEventAccepted)"] -->|EventListener| Inc["IncrementalAggregationService"]
    Catchup["AggregationCatchupService (Checkpoint Poll)"] -->|Pending raw events| Inc
    Inc --> Ensure["Ensure & Lock Row (FOR UPDATE)"]
    Ensure --> Filter["MetricFilterEvaluator (AND)"]
    Filter --> Claim["Claim (aggregation_id, usage_event_id) ON CONFLICT DO NOTHING"]
    Claim --> Update["Update usage_aggregations + Insert aggregation_revisions"]
    Update --> Evict["Evict Redis Cache (afterCommit) + Publish UsageAggregatedEvent"]
    API["UsageAggregationController"] -->|Query| Service["AggregationQueryAndRecomputationService"]
    API -->|Recompute / Reconcile| Exec["AggregationTransactionalExecutor (pg_advisory_xact_lock)"]
```

---

## 3. Module Boundaries & Downstream Ready Contracts

- `metering` remains strictly dependent only on `shared::api`, `shared::exception`, and `customer::api`.
- Phase 5 (`catalogue`), Phase 6 (`subscription`), and Phase 8 (`invoicing`) consume [UsageAggregationQueryApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/api/UsageAggregationQueryApi.java) and [UsageAggregatedEvent.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/api/UsageAggregatedEvent.java) cleanly across Spring Modulith interfaces without accessing `metering` repositories directly.
- Resolved derived metrics via `MetricDefinition.sourceMetricCode` are automatically evaluated alongside the direct `metricId` stored on `usage_events`, allowing one raw usage stream to materialize multiple filtered metrics.
