# Metric Catalogue & Filter Model Design (Phase 3)

## 1. Billable Metric Model (`MetricDefinition`)

Stored in PostgreSQL table `metric_definitions` and managed through [MetricCatalogueService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/MetricCatalogueService.java).

| Field | Type / Column | Validation & Semantics |
|---|---|---|
| `id` | `UUID` (`id`) | Time-ordered UUIDv7 primary key |
| `organizationId` | `UUID` (`organization_id`) | Always resolved from verified tenant membership (`OrganizationContextResolver`), never from request payloads |
| `code` | `VARCHAR(100)` (`code`) | Normalized uppercase via [MetricCodeNormalizer.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/domain/MetricCodeNormalizer.java) (`^[A-Za-z][A-Za-z0-9_.-]{1,99}$`); unique per `(organization_id, code)` (`uq_metric_definitions_org_code`) |
| `sourceMetricCode` | `VARCHAR(100)` (`source_metric_code`) | Defaults to `code` when omitted; enables multiple filtered metrics over a single raw event stream in Phase 4 |
| `name`, `description`, `unit` | `VARCHAR` | Required non-blank `name` (≤ 150) and `unit` (≤ 50); optional trimmed `description` (≤ 500) |
| `aggregationType` | `AggregationType` (`aggregation_type`) | `SUM`, `COUNT`, `MAXIMUM`, `UNIQUE_COUNT`, `LATEST_VALUE` |
| `eventProperty` | `VARCHAR(100)` (`event_property`) | Validated against `^[a-zA-Z][a-zA-Z0-9_]{0,63}$` |
| `eventPropertyType` | `PropertyDataType` (`event_property_type`) | Optional (`STRING`, `NUMBER`, `BOOLEAN`); checked for semantic compatibility |
| `status` & `active` | `MetricStatus`, `BOOLEAN` | `ACTIVE` (`active = true`) or `ARCHIVED` (`active = false`) |
| `metadata` | `JSONB` | Validated flat map (≤ 20 entries, safe keys, primitive values) |
| `version` | `BIGINT` (`@Version`) | Optimistic locking guard preventing lost concurrent edits |

---

## 2. Aggregation Type Validation Matrix

Enforced at creation and update in [MetricConfigurationValidator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/domain/MetricConfigurationValidator.java):

| Aggregation Type | `eventProperty` Requirement | `eventPropertyType` Constraint | Event Compatibility at Ingestion |
|---|---|---|---|
| `COUNT` | Optional (blank allowed) | Any if specified | Validates quantity `>= 0` (if `eventProperty` is set, verifies presence/type) |
| `SUM` | Optional (targets `quantity` if null) | If property specified, must be `NUMBER` (rejects `STRING`, `BOOLEAN`) | Requires valid numeric `quantity` (`NUMERIC(24,6)`); if `eventProperty` is set, requires finite `NUMBER` value |
| `MAXIMUM` | Optional (targets `quantity` if null) | If property specified, must be `NUMBER` | Requires valid numeric `quantity`; if `eventProperty` is set, requires finite `NUMBER` value |
| `UNIQUE_COUNT` | **Mandatory non-blank** | `STRING`, `NUMBER`, or `BOOLEAN` | Rejects event (`INVALID_EVENT_PROPERTY`) if `eventProperty` is missing in `properties` |
| `LATEST_VALUE` | Optional (targets numeric `quantity` if null, else named property) | If specified, must be `NUMBER` | Preserves ordered `(event_timestamp, id)` value for Phase 4 resolution |

---

## 3. Event Property & Filter Design

### 3.1 Safe Property Constraints
Enforced in [PropertyValidator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/domain/PropertyValidator.java):
- Key syntax: `^[a-zA-Z][a-zA-Z0-9_]{0,63}$` (blocks SQL-unsafe punctuation, dots, spaces, and injection payloads).
- Max keys per event: `32` (`meterflow.ingestion.max-properties-per-event`).
- Allowed values: `String` (`<= 512` chars), finite numbers normalized to stripped `BigDecimal`, and `Boolean`.
- Disallowed values: `null` values, nested `Map` objects, collections, arrays, and `NaN` / infinite floating-point numbers.

### 3.2 Filter Compatibility Matrix (`MetricFilter`)
Persisted in `metric_filters` (`property_name`, `property_type`, `operator`, JSONB `filter_value`):

| `PropertyDataType` | Supported `FilterOperator` Values | Rejected Operators | Value Shape Rules |
|---|---|---|---|
| `STRING` | `EQUALS`, `NOT_EQUALS`, `IN` | `GREATER_THAN`, `GREATER_THAN_OR_EQUAL`, `LESS_THAN`, `LESS_THAN_OR_EQUAL` | Non-blank string ≤ 256 chars (`1..50` items for `IN`) |
| `NUMBER` | All 7 (`EQUALS`, `NOT_EQUALS`, `IN`, `GREATER_THAN`, `GREATER_THAN_OR_EQUAL`, `LESS_THAN`, `LESS_THAN_OR_EQUAL`) | None | Finite numbers (`1..50` numbers for `IN`) |
| `BOOLEAN` | `EQUALS`, `NOT_EQUALS` | `IN`, range operators | Boolean scalar only |

---

## 4. Metric Lifecycle & Governance Rules

- **Permissions**: Creating, updating, and archiving metrics require `OrganizationPermission.BILLING_MANAGE` (`OWNER`, `BILLING_ADMIN`). Reading/listing requires `OrganizationPermission.ORG_READ`.
- **In-Use Protection**: Once `usage_events` reference a `metric_id`, mutating `aggregationType` or `eventProperty` is blocked with HTTP `409 METRIC_IN_USE`.
- **No Hard Deletes**: Metrics are archived via `POST /api/v1/metrics/{metricId}/archive`, transitioning `status = ARCHIVED` and `active = false`. Archived metrics cannot be edited (`409 METRIC_ARCHIVED`) and reject new ingested events.
