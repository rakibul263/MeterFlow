# Aggregation Algorithms & Edge-Case Semantics (Phase 4)

Implemented uniformly across [AggregationAccumulator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/domain/AggregationAccumulator.java), [EventValueExtractor.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/domain/EventValueExtractor.java), [DistinctValueCanonicalizer.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/domain/DistinctValueCanonicalizer.java), and [IncrementalAggregationService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/IncrementalAggregationService.java).

## 1. `SUM`
- **Calculation**: Exact `BigDecimal` addition without floating-point arithmetic, backed by `NUMERIC(24,6)`.
- **Source Value**: If `eventProperty` is set on the metric, extracts finite numeric property (`NUMBER`); otherwise uses `usage_events.quantity`. Events missing the configured numeric property record `SKIPPED_NO_VALUE`.
- **Empty Window**: `aggregatedValue = 0`, `eventCount = 0`.

## 2. `COUNT`
- **Calculation**: Counts distinct persisted `usage_event_id` entries matching metric filters (`event_count` & `BigDecimal.valueOf(eventCount)`). Event `quantity` does not change `COUNT`. If `eventProperty` is set on a `COUNT` metric, only events with a non-null target property qualify.
- **Empty Window**: `aggregatedValue = 0`, `eventCount = 0`.

## 3. `MAXIMUM`
- **Calculation**: Exact `BigDecimal.max` over qualifying numeric values (`quantity` or numeric `eventProperty`), handling positive, negative property numbers, decimals, and equal value ties cleanly.
- **Empty Window**: `aggregatedValue = null` (`eventCount = 0`), distinguishing empty windows cleanly from `0` or negative measurements.

## 4. `UNIQUE_COUNT` (100% Exact)
- **Calculation**: Exact cardinality using PostgreSQL table `usage_aggregation_distinct_values (aggregation_id, distinct_key_hash)` (`PRIMARY KEY` + `ON CONFLICT DO NOTHING`) — zero approximate algorithms (no HyperLogLog).
- **Type-Aware Canonicalization**: Prefix-tagged SHA-256 hashes ensure `"123"` (`S:123`) and numeric `123` (`N:123`) remain distinct while equivalent decimals (`10` and `10.00`) collapse cleanly (`N:10`).
- **Missing / Null Properties**: Events missing `eventProperty` or containing `null` are recorded `SKIPPED_NO_VALUE` and do not inflate unique counts.
- **Empty Window**: `aggregatedValue = 0`, `eventCount = 0`.

## 5. `LATEST_VALUE` (Deterministic)
- **Ordering**: Orders strictly by `event_timestamp` (UTC), **never `ingested_at`**, with deterministic tie-breaking via lexicographical UUIDv7 comparison (`candidateId.toString().compareTo(currentId.toString()) > 0`, matching PostgreSQL unsigned UUID byte comparison).
- **Type Preservation**: Stores `NUMERIC(24,6)` inside `aggregated_value` when numeric, while preserving `latest_value_text` (`<= 512` chars) and `latest_value_type` (`NUMBER`, `STRING`, `BOOLEAN`) for typed inspection.
- **Out-of-Order & Late Events**: An arriving event older than `latest_event_timestamp` updates `event_count` & trace history (`LATE_APPLIED`) while preserving the newer latest value unchanged.
- **Empty Window**: `aggregatedValue = null`, `latestEventTimestamp = null`, `latestEventId = null`, `eventCount = 0`.
