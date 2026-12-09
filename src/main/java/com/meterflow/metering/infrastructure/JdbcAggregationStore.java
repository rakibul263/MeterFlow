package com.meterflow.metering.infrastructure;

import com.meterflow.metering.api.AggregationRevisionReason;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.ContributionStatus;
import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.MetricFilterDto;
import com.meterflow.metering.api.ProcessingStatus;
import com.meterflow.metering.api.PropertyDataType;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.metering.domain.AggregatableUsageRecord;
import com.meterflow.metering.domain.DistinctValueCanonicalizer;
import com.meterflow.shared.api.UuidV7Generator;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Concurrency-safe PostgreSQL JDBC engine for atomic row locking, idempotent event contribution claiming,
 * exact distinct-set persistence, keyset cursor streaming, and revision logging.
 */
@Repository
public class JdbcAggregationStore {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private static final String ENSURE_AGG_SQL = """
            INSERT INTO usage_aggregations (
                id, organization_id, customer_id, metric_definition_id, granularity,
                window_start, window_end, aggregation_type, aggregated_value,
                event_count, result_revision, source_version, applied_filters_snapshot,
                calculated_at, version, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 1, ?, ?::jsonb, ?, 0, ?, ?)
            ON CONFLICT (organization_id, customer_id, metric_definition_id, granularity, window_start, window_end, aggregation_type)
            DO NOTHING
            """;

    private static final String LOCK_AGG_SQL = """
            SELECT id, organization_id, customer_id, metric_definition_id, granularity,
                   window_start, window_end, aggregation_type, aggregated_value,
                   latest_value_text, latest_value_type, event_count,
                   first_event_timestamp, last_event_timestamp, latest_event_timestamp,
                   latest_event_id, result_revision, source_version
            FROM usage_aggregations
            WHERE organization_id = ?
              AND customer_id = ?
              AND metric_definition_id = ?
              AND granularity = ?
              AND window_start = ?
              AND window_end = ?
              AND aggregation_type = ?
            FOR UPDATE
            """;

    private static final String UPDATE_AGG_SQL = """
            UPDATE usage_aggregations
            SET aggregated_value = ?,
                latest_value_text = ?,
                latest_value_type = ?,
                event_count = ?,
                first_event_timestamp = ?,
                last_event_timestamp = ?,
                latest_event_timestamp = ?,
                latest_event_id = ?,
                result_revision = ?,
                source_version = ?,
                applied_filters_snapshot = ?::jsonb,
                calculated_at = ?,
                updated_at = ?,
                version = version + 1
            WHERE id = ?
            """;

    private static final String CLAIM_PROCESSING_SQL = """
            INSERT INTO aggregation_event_processing (
                id, aggregation_id, usage_event_id, organization_id, metric_definition_id,
                event_timestamp, contribution_status, contributed_value, applied_at_revision, processed_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (aggregation_id, usage_event_id) DO NOTHING
            """;

    private static final String INSERT_DISTINCT_SQL = """
            INSERT INTO usage_aggregation_distinct_values (
                aggregation_id, distinct_key_hash, raw_value_type, raw_distinct_value, created_at
            ) VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (aggregation_id, distinct_key_hash) DO NOTHING
            """;

    private static final String INSERT_REVISION_SQL = """
            INSERT INTO aggregation_revisions (
                id, aggregation_id, revision_number, reason,
                previous_value, new_value, previous_event_count, new_event_count,
                trigger_event_id, run_id, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String WINDOW_EVENTS_FIRST_PAGE_SQL = """
            SELECT id, organization_id, customer_id, metric_id, metric_code_snapshot,
                   quantity, event_timestamp, ingested_at, properties::text,
                   late_arrival_status, processing_status
            FROM usage_events
            WHERE organization_id = ?
              AND customer_id = ?
              AND (metric_id = ? OR metric_code_snapshot = ?)
              AND event_timestamp >= ?
              AND event_timestamp < ?
            ORDER BY event_timestamp ASC, id ASC
            LIMIT ?
            """;

    private static final String WINDOW_EVENTS_CURSOR_PAGE_SQL = """
            SELECT id, organization_id, customer_id, metric_id, metric_code_snapshot,
                   quantity, event_timestamp, ingested_at, properties::text,
                   late_arrival_status, processing_status
            FROM usage_events
            WHERE organization_id = ?
              AND customer_id = ?
              AND (metric_id = ? OR metric_code_snapshot = ?)
              AND event_timestamp >= ?
              AND event_timestamp < ?
              AND (event_timestamp, id) > (?, ?)
            ORDER BY event_timestamp ASC, id ASC
            LIMIT ?
            """;

    private static final String PENDING_EVENTS_FIRST_PAGE_SQL = """
            SELECT id, organization_id, customer_id, metric_id, metric_code_snapshot,
                   quantity, event_timestamp, ingested_at, properties::text,
                   late_arrival_status, processing_status
            FROM usage_events
            WHERE processing_status = 'PENDING'
            ORDER BY ingested_at ASC, id ASC
            LIMIT ?
            """;

    private static final String PENDING_EVENTS_CURSOR_PAGE_SQL = """
            SELECT id, organization_id, customer_id, metric_id, metric_code_snapshot,
                   quantity, event_timestamp, ingested_at, properties::text,
                   late_arrival_status, processing_status
            FROM usage_events
            WHERE processing_status = 'PENDING'
              AND (ingested_at, id) > (?, ?)
            ORDER BY ingested_at ASC, id ASC
            LIMIT ?
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public JdbcAggregationStore(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public void acquireAdvisoryTransactionLock(String lockScopeKey) {
        jdbcTemplate.queryForObject("SELECT pg_advisory_xact_lock(hashtext(?))", Object.class, lockScopeKey);
    }

    public EnsureLockResult ensureAndLockAggregation(
            UUID organizationId,
            UUID customerId,
            UUID metricDefinitionId,
            WindowGranularity granularity,
            Instant windowStart,
            Instant windowEnd,
            AggregationType aggregationType,
            long sourceVersion,
            List<MetricFilterDto> filters,
            Instant now
    ) {
        BigDecimal initialValue = switch (aggregationType) {
            case SUM, COUNT, UNIQUE_COUNT -> BigDecimal.ZERO;
            case MAXIMUM, LATEST_VALUE -> null;
        };
        OffsetDateTime utcStart = OffsetDateTime.ofInstant(windowStart, ZoneOffset.UTC);
        OffsetDateTime utcEnd = OffsetDateTime.ofInstant(windowEnd, ZoneOffset.UTC);
        OffsetDateTime utcNow = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);

        int inserted = jdbcTemplate.update(
                ENSURE_AGG_SQL,
                UuidV7Generator.next(),
                organizationId,
                customerId,
                metricDefinitionId,
                granularity.name(),
                utcStart,
                utcEnd,
                aggregationType.name(),
                initialValue,
                sourceVersion,
                serializeJson(filters != null ? filters : List.of()),
                utcNow,
                utcNow,
                utcNow
        );

        LockedAggregationRow locked = jdbcTemplate.queryForObject(
                LOCK_AGG_SQL,
                this::mapLockedRow,
                organizationId,
                customerId,
                metricDefinitionId,
                granularity.name(),
                utcStart,
                utcEnd,
                aggregationType.name()
        );
        return new EnsureLockResult(locked, inserted == 1);
    }

    public boolean tryClaimEventContribution(
            UUID aggregationId,
            UUID usageEventId,
            UUID organizationId,
            UUID metricDefinitionId,
            Instant eventTimestamp,
            ContributionStatus status,
            BigDecimal contributedValue,
            long appliedAtRevision,
            Instant now
    ) {
        int rows = jdbcTemplate.update(
                CLAIM_PROCESSING_SQL,
                UuidV7Generator.next(),
                aggregationId,
                usageEventId,
                organizationId,
                metricDefinitionId,
                OffsetDateTime.ofInstant(eventTimestamp, ZoneOffset.UTC),
                status.name(),
                contributedValue,
                appliedAtRevision,
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC)
        );
        return rows == 1;
    }

    public boolean tryInsertDistinctValue(
            UUID aggregationId,
            DistinctValueCanonicalizer.CanonicalDistinctKey key,
            Instant now
    ) {
        int rows = jdbcTemplate.update(
                INSERT_DISTINCT_SQL,
                aggregationId,
                key.hashHex(),
                key.valueType().name(),
                key.rawDisplayValue(),
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC)
        );
        return rows == 1;
    }

    public void updateAggregation(
            UUID aggregationId,
            BigDecimal aggregatedValue,
            String latestValueText,
            PropertyDataType latestValueType,
            long eventCount,
            Instant firstEventTimestamp,
            Instant lastEventTimestamp,
            Instant latestEventTimestamp,
            UUID latestEventId,
            long resultRevision,
            long sourceVersion,
            List<MetricFilterDto> filtersSnapshot,
            Instant now
    ) {
        OffsetDateTime utcNow = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        jdbcTemplate.update(
                UPDATE_AGG_SQL,
                aggregatedValue,
                latestValueText,
                latestValueType != null ? latestValueType.name() : null,
                eventCount,
                toUtcOrNull(firstEventTimestamp),
                toUtcOrNull(lastEventTimestamp),
                toUtcOrNull(latestEventTimestamp),
                latestEventId,
                resultRevision,
                sourceVersion,
                serializeJson(filtersSnapshot != null ? filtersSnapshot : List.of()),
                utcNow,
                utcNow,
                aggregationId
        );
    }

    public void insertRevision(
            UUID aggregationId,
            long revisionNumber,
            AggregationRevisionReason reason,
            BigDecimal previousValue,
            BigDecimal newValue,
            Long previousEventCount,
            long newEventCount,
            UUID triggerEventId,
            UUID runId,
            Instant now
    ) {
        jdbcTemplate.update(
                INSERT_REVISION_SQL,
                UuidV7Generator.next(),
                aggregationId,
                revisionNumber,
                reason.name(),
                previousValue,
                newValue,
                previousEventCount,
                newEventCount,
                triggerEventId,
                runId,
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC)
        );
    }

    public void clearStateForAtomicRecompute(UUID aggregationId) {
        jdbcTemplate.update("DELETE FROM usage_aggregation_distinct_values WHERE aggregation_id = ?", aggregationId);
        jdbcTemplate.update("DELETE FROM aggregation_event_processing WHERE aggregation_id = ?", aggregationId);
    }

    public void insertDistinctValuesBatch(
            UUID aggregationId,
            Collection<DistinctValueCanonicalizer.CanonicalDistinctKey> keys,
            Instant now
    ) {
        if (keys == null || keys.isEmpty()) {
            return;
        }
        List<DistinctValueCanonicalizer.CanonicalDistinctKey> list = new ArrayList<>(keys);
        OffsetDateTime utcNow = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        jdbcTemplate.batchUpdate(INSERT_DISTINCT_SQL, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                var key = list.get(i);
                ps.setObject(1, aggregationId);
                ps.setString(2, key.hashHex());
                ps.setString(3, key.valueType().name());
                ps.setString(4, key.rawDisplayValue());
                ps.setObject(5, utcNow);
            }

            @Override
            public int getBatchSize() {
                return list.size();
            }
        });
    }

    public void insertProcessingBatch(List<ProcessingInsertRow> rows, Instant now) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        OffsetDateTime utcNow = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        jdbcTemplate.batchUpdate(CLAIM_PROCESSING_SQL, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                ProcessingInsertRow r = rows.get(i);
                ps.setObject(1, UuidV7Generator.next());
                ps.setObject(2, r.aggregationId());
                ps.setObject(3, r.usageEventId());
                ps.setObject(4, r.organizationId());
                ps.setObject(5, r.metricDefinitionId());
                ps.setObject(6, OffsetDateTime.ofInstant(r.eventTimestamp(), ZoneOffset.UTC));
                ps.setString(7, r.contributionStatus().name());
                if (r.contributedValue() != null) {
                    ps.setBigDecimal(8, r.contributedValue());
                } else {
                    ps.setNull(8, Types.NUMERIC);
                }
                ps.setLong(9, r.appliedAtRevision());
                ps.setObject(10, utcNow);
            }

            @Override
            public int getBatchSize() {
                return rows.size();
            }
        });
    }

    public Optional<AggregatableUsageRecord> fetchUsageEventById(UUID eventId) {
        List<AggregatableUsageRecord> rows = jdbcTemplate.query(
                """
                SELECT id, organization_id, customer_id, metric_id, metric_code_snapshot,
                       quantity, event_timestamp, ingested_at, properties::text,
                       late_arrival_status, processing_status
                FROM usage_events
                WHERE id = ?
                """,
                this::mapUsageRecord,
                eventId
        );
        return rows.stream().findFirst();
    }

    public List<AggregatableUsageRecord> fetchWindowEventsPage(
            UUID organizationId,
            UUID customerId,
            UUID metricId,
            String sourceMetricCode,
            Instant windowStart,
            Instant windowEnd,
            Instant cursorTs,
            UUID cursorId,
            int limit
    ) {
        OffsetDateTime startOd = OffsetDateTime.ofInstant(windowStart, ZoneOffset.UTC);
        OffsetDateTime endOd = OffsetDateTime.ofInstant(windowEnd, ZoneOffset.UTC);
        if (cursorTs == null || cursorId == null) {
            return jdbcTemplate.query(
                    WINDOW_EVENTS_FIRST_PAGE_SQL,
                    this::mapUsageRecord,
                    organizationId, customerId, metricId, sourceMetricCode, startOd, endOd, limit
            );
        }
        return jdbcTemplate.query(
                WINDOW_EVENTS_CURSOR_PAGE_SQL,
                this::mapUsageRecord,
                organizationId, customerId, metricId, sourceMetricCode, startOd, endOd,
                OffsetDateTime.ofInstant(cursorTs, ZoneOffset.UTC), cursorId, limit
        );
    }

    public List<AggregatableUsageRecord> fetchPendingEventsPage(Instant cursorIngestedAt, UUID cursorId, int limit) {
        if (cursorIngestedAt == null || cursorId == null) {
            return jdbcTemplate.query(PENDING_EVENTS_FIRST_PAGE_SQL, this::mapUsageRecord, limit);
        }
        return jdbcTemplate.query(
                PENDING_EVENTS_CURSOR_PAGE_SQL,
                this::mapUsageRecord,
                OffsetDateTime.ofInstant(cursorIngestedAt, ZoneOffset.UTC), cursorId, limit
        );
    }

    public void markUsageEventProcessedIfPending(UUID eventId, ProcessingStatus nextStatus) {
        jdbcTemplate.update(
                "UPDATE usage_events SET processing_status = ? WHERE id = ? AND processing_status = 'PENDING'",
                nextStatus.name(),
                eventId
        );
    }

    public long countPendingRawEvents() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM usage_events WHERE processing_status = 'PENDING'",
                Long.class
        );
        return count != null ? count : 0L;
    }

    private LockedAggregationRow mapLockedRow(ResultSet rs, int rowNum) throws SQLException {
        String latestTypeRaw = rs.getString("latest_value_type");
        return new LockedAggregationRow(
                rs.getObject("id", UUID.class),
                rs.getObject("organization_id", UUID.class),
                rs.getObject("customer_id", UUID.class),
                rs.getObject("metric_definition_id", UUID.class),
                WindowGranularity.valueOf(rs.getString("granularity")),
                rs.getObject("window_start", OffsetDateTime.class).toInstant(),
                rs.getObject("window_end", OffsetDateTime.class).toInstant(),
                AggregationType.valueOf(rs.getString("aggregation_type")),
                rs.getBigDecimal("aggregated_value"),
                rs.getString("latest_value_text"),
                latestTypeRaw != null ? PropertyDataType.valueOf(latestTypeRaw) : null,
                rs.getLong("event_count"),
                toInstantOrNull(rs.getObject("first_event_timestamp", OffsetDateTime.class)),
                toInstantOrNull(rs.getObject("last_event_timestamp", OffsetDateTime.class)),
                toInstantOrNull(rs.getObject("latest_event_timestamp", OffsetDateTime.class)),
                rs.getObject("latest_event_id", UUID.class),
                rs.getLong("result_revision"),
                rs.getLong("source_version")
        );
    }

    private AggregatableUsageRecord mapUsageRecord(ResultSet rs, int rowNum) throws SQLException {
        return new AggregatableUsageRecord(
                rs.getObject("id", UUID.class),
                rs.getObject("organization_id", UUID.class),
                rs.getObject("customer_id", UUID.class),
                rs.getObject("metric_id", UUID.class),
                rs.getString("metric_code_snapshot"),
                rs.getBigDecimal("quantity"),
                rs.getObject("event_timestamp", OffsetDateTime.class).toInstant(),
                rs.getObject("ingested_at", OffsetDateTime.class).toInstant(),
                deserializeMap(rs.getString("properties")),
                LateArrivalStatus.valueOf(rs.getString("late_arrival_status")),
                ProcessingStatus.valueOf(rs.getString("processing_status"))
        );
    }

    private OffsetDateTime toUtcOrNull(Instant instant) {
        return instant != null ? OffsetDateTime.ofInstant(instant, ZoneOffset.UTC) : null;
    }

    private Instant toInstantOrNull(OffsetDateTime od) {
        return od != null ? od.toInstant() : null;
    }

    private String serializeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize JSONB value", ex);
        }
    }

    private Map<String, Object> deserializeMap(String json) {
        try {
            if (json == null || json.isBlank()) {
                return Map.of();
            }
            return objectMapper.readValue(json, MAP_TYPE);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize event properties JSONB", ex);
        }
    }

    public record EnsureLockResult(LockedAggregationRow row, boolean newlyCreated) {
    }

    public record LockedAggregationRow(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID metricDefinitionId,
            WindowGranularity granularity,
            Instant windowStart,
            Instant windowEnd,
            AggregationType aggregationType,
            BigDecimal aggregatedValue,
            String latestValueText,
            PropertyDataType latestValueType,
            long eventCount,
            Instant firstEventTimestamp,
            Instant lastEventTimestamp,
            Instant latestEventTimestamp,
            UUID latestEventId,
            long resultRevision,
            long sourceVersion
    ) {
    }

    public record ProcessingInsertRow(
            UUID aggregationId,
            UUID usageEventId,
            UUID organizationId,
            UUID metricDefinitionId,
            Instant eventTimestamp,
            ContributionStatus contributionStatus,
            BigDecimal contributedValue,
            long appliedAtRevision
    ) {
    }
}
