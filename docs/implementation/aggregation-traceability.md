# Aggregation Traceability & REST API Reference (Phase 4)

All endpoints reside in [UsageAggregationController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/api/UsageAggregationController.java), enforce Bearer JWT + tenant membership via [OrganizationContextResolver.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/OrganizationContextResolver.java), and return RFC 9457 Problem Details on errors.

## 1. Endpoints

| Method & Path | Permission | Purpose | Parameters / Payload |
|---|---|---|---|
| `GET /api/v1/usage/aggregations` | `ORG_READ` | Paginated tenant rollups | Query `customerId`, `metricId`, `granularity`, `windowStartFrom`, `windowEndTo`, `page`, `size` (`1..100`) |
| `GET /api/v1/usage/aggregations/{aggregationId}` | `ORG_READ` | Fetch single aggregation result | Path `aggregationId` (`404` if outside organization; Redis read-through cache if enabled) |
| `GET /api/v1/usage/aggregations/{aggregationId}/trace` | `ORG_READ` | Full explainability & source trace | Path `aggregationId`, query `page`, `size` (`1..100`) |
| `POST /api/v1/usage/aggregations/recompute` | `BILLING_MANAGE` (`OWNER`, `BILLING_ADMIN`) | Trigger recomputation or reconciliation | Body [RecomputeAggregationRequest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/api/RecomputeAggregationRequest.java) (`reconcileOnly`, `applyCorrectionsOnMismatch` optional) |
| `GET /api/v1/usage/aggregations/runs/{runId}` | `ORG_READ` | Inspect run status & mismatches | Path `runId` |

---

## 2. Scalable Source-Event Traceability (`GET .../trace`)

Instead of embedding millions of UUIDs in a single JSON column, traceability is normalized into `aggregation_event_processing` with composite index `(aggregation_id, contribution_status, event_timestamp DESC, usage_event_id DESC)`.

`UsageAggregationTraceResponse` returns:
- Tenant (`organizationId`, `customerId`) & metric snapshot (`metricId`, `metricCode`, `metricName`, `unit`, `aggregationType`, `eventProperty`).
- Half-open interval boundaries `[windowStart, windowEnd)` and `granularity`.
- `appliedFilters` JSONB snapshot active when computed.
- Current values (`aggregatedValue`, `latestValueText`, `latestValueType`, `eventCount`, `resultRevision`, `sourceVersion`, `calculatedAt`).
- `revisionHistory`: Recent entries from `aggregation_revisions` explaining why the aggregate changed (`INITIAL_INGESTION`, `INCREMENTAL_UPDATE`, `LATE_EVENT_CORRECTION`, `RECOMPUTATION`, `RECONCILIATION_CORRECTION`).
- `sourceEvents`: Paginated `PagedResponse<TracedSourceEventResponse>` detailing each source event's `eventId`, `quantity`, `eventTimestamp`, `ingestedAt`, `contributionStatus` (`APPLIED`, `LATE_APPLIED`, `FILTERED_OUT`, `SKIPPED_NO_VALUE`), `contributedValue`, `lateArrivalStatus`, and `appliedAtRevision`.
