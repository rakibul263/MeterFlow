# Late-Arriving Event Policy & FR1 Boundary Contract (Phase 3)

## 1. Functional Requirement (FR1)

Events arriving up to **72 hours after a billing period closes** must be preserved as billable adjustments. Because subscription billing periods belong to Phase 6 (`subscription`), Phase 3 establishes deterministic timestamp separation, ingestion classification metadata, and a clean cross-module boundary without prematurely creating fake subscriptions or hardcoded calendar-month rules.

---

## 2. Timestamp Separation & Window Validation

Every ingested event stores both:
- `event_timestamp` (`TIMESTAMPTZ`, microsecond-normalized UTC): Authoritative client-reported usage occurrence time, **never overwritten**.
- `ingested_at` (`TIMESTAMPTZ`, UTC from `ClockProvider.now()`): Authoritative server arrival time recorded at ingestion.

Pre-classification guardrails ([MeterFlowIngestionProperties.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/MeterFlowIngestionProperties.java)):
- Future skew > `maxFutureSkew` (`PT5M`): Rejected per-item with `EVENT_TIMESTAMP_OUT_OF_RANGE`.
- Stale event older than `maxEventAge` (`P180D`): Rejected per-item with `EVENT_TIMESTAMP_OUT_OF_RANGE`.

---

## 3. Classification Logic (`LateArrivalClassifier`)

Implemented in [LateArrivalClassifier.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/LateArrivalClassifier.java) using [BillingPeriodBoundaryProvider.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/api/BillingPeriodBoundaryProvider.java):

| Condition | `late_arrival_status` | `processing_status` | Outbox Queued? | Semantics |
|---|---|---|---|---|
| `findClosedPeriodBoundary` empty (Phase 3 default) | `PENDING_PERIOD_RESOLUTION` | `PENDING` | Yes | Both `event_timestamp` and `ingested_at` persisted for Phase 4/6 period evaluation |
| `periodCloseAt` known & `ingestedAt <= periodCloseAt` | `ON_TIME` | `PENDING` | Yes | Normal period ingestion |
| `periodCloseAt` known & `0 < ingestedAt - periodCloseAt <= 72h` | `LATE_WITHIN_GRACE` | `PENDING` | Yes | Eligible for Phase 4/7 marginal adjustment generation (`LATE_ADJUSTMENT` when aggregated) |
| `periodCloseAt` known & `ingestedAt - periodCloseAt > 72h` | `BEYOND_GRACE_WINDOW` | `EXPIRED_BEYOND_GRACE` | **No (Quarantined)** | Persisted immutably in `usage_events` for audit & idempotency without triggering automated billing |

---

## 4. Phase 6 & Phase 7 Integration Contract

1. **Phase 6 (`subscription`)**: Registers a concrete `BillingPeriodBoundaryProvider` bean overriding [NoOpBillingPeriodBoundaryProvider.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/NoOpBillingPeriodBoundaryProvider.java) (`@Primary`) to resolve `period_end` UTC boundaries per `(organizationId, customerId, eventTimestamp)`.
2. **Phase 4 / Phase 7 (`metering` adjustments + `invoicing`)**: Consumes [UsageEventAccepted.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/api/UsageEventAccepted.java) carrying `eventTimestamp`, `ingestedAt`, and `lateArrivalStatus` (`LATE_WITHIN_GRACE` vs `ON_TIME`), creating adjustment lines cleanly while keeping `EXPIRED_BEYOND_GRACE` events quarantined.
