# Usage Event Idempotency & Duplicate Prevention Strategy (Phase 3)

## 1. Uniqueness Scope

- **Tenant-Scoped Composite Uniqueness**: `uq_usage_events_org_idempotency UNIQUE (organization_id, idempotency_key)` on table `usage_events`.
- **Phase 0 Alignment Note**: Phase 0 (`constraints-and-indexes.md`) defined `UNIQUE (customer_id, idempotency_key)` prior to Phase 2 introducing `organizations` as the multi-tenant owner boundary above downstream billing `customerId` accounts. Enforcing `(organization_id, idempotency_key)` with `customerId` included inside `payload_hash` prevents two organizations from colliding on keys while immediately flagging accidental reuse of the same `idempotency_key` across two different downstream `customerId` accounts inside one organization as `IDEMPOTENCY_CONFLICT`.

---

## 2. Canonical Payload Hash (`CanonicalEventHasher`)

Each event computes a 64-character lowercase SHA-256 hex digest over **length-prefixed UTF-8 binary frames** in [CanonicalEventHasher.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/domain/CanonicalEventHasher.java):

1. `organizationId` (UUID canonical string)
2. `customerId` (UUID canonical string)
3. `normalizedMetricCode` (trimmed uppercase string)
4. `canonicalQuantity` (`BigDecimal` with trailing zeros stripped; all zeros unified to `"0"`)
5. `eventTimestamp` (UTC instant truncated to microseconds `ChronoUnit.MICROS`)
6. `properties` (`TreeMap<String, Object>` sorted lexicographically by key; numeric values stripped and normalized as `"N:<plain>"`, booleans as `"B:<bool>"`, strings as `"S:<val>"`)

Notice that retry batches carrying equivalent numbers (`10` vs `10.00`), reordered JSON keys (`{"b":1,"a":2}` vs `{"a":2,"b":1}`), or equivalent timezone offsets representing the same UTC instant (`2026-12-08T10:30:00Z` vs `2026-12-08T16:30:00+06:00`) hash identically and are recognized cleanly as idempotent duplicates rather than false conflicts. Server metadata (`batchId`, `ingestedAt`) is excluded from identity hashing because network retries naturally happen later in new HTTP batches.

---

## 3. Atomic Concurrency & Conflict Resolution

Implemented in [JdbcUsageEventStore.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/infrastructure/JdbcUsageEventStore.java) and [BatchIngestionService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/metering/application/BatchIngestionService.java):

1. **Intra-Batch Deduplication**: Within the same request, repeated occurrences of an `idempotencyKey` compare hashes against the first candidate (`DUPLICATE` if identical, `CONFLICT` if different) before DB submission.
2. **Database-Serialized Bulk Insert**: Executes one PostgreSQL `INSERT INTO usage_events (...) SELECT ... FROM UNNEST(...) ON CONFLICT (organization_id, idempotency_key) DO NOTHING RETURNING id, idempotency_key`.
   - Under concurrent HTTP requests with the same key, PostgreSQL's unique B-tree index serializes conflicting inserts cleanly; exactly one transaction wins the `RETURNING` row and queues `outbox_events`.
3. **Readback Disambiguation**: Conflicted keys (keys absent from `RETURNING`) are loaded via `SELECT id, idempotency_key, payload_hash, late_arrival_status, processing_status WHERE organization_id = ? AND idempotency_key = ANY(?)`:
   - Matching `payload_hash` → Result item marked **`DUPLICATE`** with original `eventId`; zero second DB row, zero modification to original quantity/timestamp, and zero duplicate outbox message.
   - Mismatched `payload_hash` → Result item marked **`CONFLICT`** (`errorCode = IDEMPOTENCY_CONFLICT`) with `eventId = null` so stored payload details from the original event are never leaked.
