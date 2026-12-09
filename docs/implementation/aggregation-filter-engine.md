# Aggregation Filter Engine (Phase 4)

Implemented in [MetricFilterEvaluator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/domain/MetricFilterEvaluator.java).

## 1. Operators & Type Compatibility Matrix

Evaluates structured predicates persisted in Phase 3's `metric_filters` table without dynamic SQL construction or executable expression strings:

| Declared `PropertyDataType` | Supported Operators | Behavior on Type Mismatch in Event Payload |
|---|---|---|
| `STRING` | `EQUALS`, `NOT_EQUALS`, `IN` | Evaluates `false` cleanly if runtime property is not a `String` (no implicit `.toString()`) |
| `NUMBER` | `EQUALS`, `NOT_EQUALS`, `IN`, `GREATER_THAN`, `GREATER_THAN_OR_EQUAL`, `LESS_THAN`, `LESS_THAN_OR_EQUAL` | Converts finite numbers to canonical stripped `BigDecimal` (`10.0 == 10`); strings like `"100"` evaluate `false` |
| `BOOLEAN` | `EQUALS`, `NOT_EQUALS` | Evaluates `false` if runtime property is not a `Boolean` |

Unsupported `(propertyType, operator)` combinations (e.g., `STRING` with `GREATER_THAN` or `BOOLEAN` with `IN`) are rejected at metric creation/update (`MetricConfigurationValidator`) and fail explicitly if encountered at runtime (`INVALID_METRIC_CONFIGURATION`).

---

## 2. Composition, Missing Properties, and Null Handling

- **Composition (`FilterCombinator`)**: Metric filter lists evaluate using logical **`AND`** composition per Phase 0 (`data-dictionary.md`), with explicit `OR` combinator support available on `MetricFilterEvaluator.matches(filters, props, combinator)`. An empty filter list matches all events (`true`).
- **Missing or Null Event Properties**: If an event omits `properties`, lacks `filter.getPropertyName()`, or has a `null` value for that key, **every operator (including `NOT_EQUALS`) evaluates to `false`** (excluded as `FILTERED_OUT`).
- **Traceability**: Filtered-out events are still recorded in `aggregation_event_processing` with `contribution_status = FILTERED_OUT` so audits can explain why an ingested event did not increment `event_count` or `aggregated_value`.
