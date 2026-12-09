# Aggregation Time-Window Model (Phase 4)

Implemented in [AggregationWindow.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/api/AggregationWindow.java) and [WindowGranularity.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/api/WindowGranularity.java).

## 1. Half-Open UTC Interval Contract

Every aggregation window represents a strict half-open UTC interval:

`[windowStartInclusive, windowEndExclusive)`

- An event with `eventTimestamp == windowStart` **belongs** to this window (`!ts.isBefore(windowStart)`).
- An event with `eventTimestamp == windowEnd` belongs strictly to the **next consecutive window** (`ts.isBefore(windowEnd)`).
- Every persisted `TIMESTAMPTZ` column, Jackson parse step, and window alignment converts explicitly to `ZoneOffset.UTC` before evaluation, isolating boundaries from DST transitions (such as US/EU spring-forward/fall-back offsets parsed from `+02:00` or `-05:00` ISO timestamps).

---

## 2. Supported Granularities

| Granularity | Window Alignment Rule | Use Case |
|---|---|---|
| `HOURLY` | `[ts.truncatedTo(HOURS), +1h)` in UTC | Fine-grained anomaly & spike rollups |
| `DAILY` | `[ts.truncatedTo(DAYS), +1d)` in UTC | Default operational rollup window (`enabledGranularities`) |
| `MONTHLY` | `[YYYY-MM-01T00:00:00Z, next month 01T00:00:00Z)` in UTC | Default operational calendar rollup (`enabledGranularities`) |
| `CUSTOM` | Explicit validated `[windowStart, windowEnd)` with `windowEnd > windowStart` | On-demand Phase 4 recomputation & Phase 6 arbitrary subscription billing periods (`[periodStart, periodEnd)`) |

Notice that Phase 4 **never hardcodes calendar-month billing** as the only billing boundary: incremental processing updates configurable generic rollups (`DAILY`, `MONTHLY`), while `UsageAggregationQueryApi.recomputeWindow(...)` and `POST /api/v1/usage/aggregations/recompute` accept any `CUSTOM` interval cleanly for Phase 6 subscription periods.

---

## 3. Event-Time Attribution

Windows are always derived from `usage_events.event_timestamp`, never `ingested_at`. Late-arriving events therefore automatically attribute back to the exact historical window in which usage occurred.
