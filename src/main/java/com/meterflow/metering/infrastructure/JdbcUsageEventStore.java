package com.meterflow.metering.infrastructure;

import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.ProcessingStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bulk PostgreSQL persistence layer using single-statement {@code UNNEST ... ON CONFLICT DO NOTHING RETURNING}
 * for race-free usage event deduplication at high throughput.
 */
@Repository
public class JdbcUsageEventStore {

    private static final String INSERT_UNNEST_SQL = """
            INSERT INTO usage_events (
                id, organization_id, customer_id, metric_id, metric_code_snapshot, batch_id,
                quantity, event_timestamp, ingested_at, idempotency_key, payload_hash,
                properties, ingestion_status, late_arrival_status, processing_status,
                schema_version, created_at
            )
            SELECT
                u.id, u.organization_id, u.customer_id, u.metric_id, u.metric_code_snapshot, u.batch_id,
                u.quantity, u.event_ts::timestamptz, u.ingested_ts::timestamptz, u.idempotency_key, u.payload_hash,
                u.properties::jsonb, u.ingestion_status, u.late_arrival_status, u.processing_status,
                u.schema_version, u.created_ts::timestamptz
            FROM UNNEST(
                ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?,
                ?, ?, ?, ?,
                ?, ?
            ) AS u(
                id, organization_id, customer_id, metric_id, metric_code_snapshot, batch_id,
                quantity, event_ts, ingested_ts, idempotency_key, payload_hash,
                properties, ingestion_status, late_arrival_status, processing_status,
                schema_version, created_ts
            )
            ON CONFLICT (organization_id, idempotency_key) DO NOTHING
            RETURNING id, idempotency_key
            """;

    private static final String LOOKUP_CONFLICTS_SQL = """
            SELECT id, idempotency_key, payload_hash, late_arrival_status, processing_status
            FROM usage_events
            WHERE organization_id = ?
              AND idempotency_key = ANY(?)
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcUsageEventStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Map<String, UUID> insertBatchReturningInsertedKeys(List<UsageEventInsertRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return Map.of();
        }
        int n = rows.size();
        UUID[] ids = new UUID[n];
        UUID[] orgIds = new UUID[n];
        UUID[] customerIds = new UUID[n];
        UUID[] metricIds = new UUID[n];
        String[] metricCodes = new String[n];
        UUID[] batchIds = new UUID[n];
        BigDecimal[] quantities = new BigDecimal[n];
        String[] eventTimestamps = new String[n];
        String[] ingestedTimestamps = new String[n];
        String[] idempotencyKeys = new String[n];
        String[] payloadHashes = new String[n];
        String[] propertiesJson = new String[n];
        String[] ingestionStatuses = new String[n];
        String[] lateArrivalStatuses = new String[n];
        String[] processingStatuses = new String[n];
        Integer[] schemaVersions = new Integer[n];
        String[] createdTimestamps = new String[n];

        for (int i = 0; i < n; i++) {
            UsageEventInsertRow r = rows.get(i);
            ids[i] = r.id();
            orgIds[i] = r.organizationId();
            customerIds[i] = r.customerId();
            metricIds[i] = r.metricId();
            metricCodes[i] = r.metricCodeSnapshot();
            batchIds[i] = r.batchId();
            quantities[i] = r.quantity();
            eventTimestamps[i] = r.eventTimestamp().toString();
            ingestedTimestamps[i] = r.ingestedAt().toString();
            idempotencyKeys[i] = r.idempotencyKey();
            payloadHashes[i] = r.payloadHash();
            propertiesJson[i] = r.propertiesJson();
            ingestionStatuses[i] = "ACCEPTED";
            lateArrivalStatuses[i] = r.lateArrivalStatus().name();
            processingStatuses[i] = r.processingStatus().name();
            schemaVersions[i] = r.schemaVersion();
            createdTimestamps[i] = r.createdAt().toString();
        }

        Map<String, UUID> insertedByKey = new HashMap<>(n * 2);
        jdbcTemplate.query(con -> {
            PreparedStatement ps = con.prepareStatement(INSERT_UNNEST_SQL);
            ps.setArray(1, con.createArrayOf("uuid", ids));
            ps.setArray(2, con.createArrayOf("uuid", orgIds));
            ps.setArray(3, con.createArrayOf("uuid", customerIds));
            ps.setArray(4, con.createArrayOf("uuid", metricIds));
            ps.setArray(5, con.createArrayOf("varchar", metricCodes));
            ps.setArray(6, con.createArrayOf("uuid", batchIds));
            ps.setArray(7, con.createArrayOf("numeric", quantities));
            ps.setArray(8, con.createArrayOf("text", eventTimestamps));
            ps.setArray(9, con.createArrayOf("text", ingestedTimestamps));
            ps.setArray(10, con.createArrayOf("varchar", idempotencyKeys));
            ps.setArray(11, con.createArrayOf("varchar", payloadHashes));
            ps.setArray(12, con.createArrayOf("text", propertiesJson));
            ps.setArray(13, con.createArrayOf("varchar", ingestionStatuses));
            ps.setArray(14, con.createArrayOf("varchar", lateArrivalStatuses));
            ps.setArray(15, con.createArrayOf("varchar", processingStatuses));
            ps.setArray(16, con.createArrayOf("int4", schemaVersions));
            ps.setArray(17, con.createArrayOf("text", createdTimestamps));
            return ps;
        }, rs -> {
            insertedByKey.put(rs.getString("idempotency_key"), rs.getObject("id", UUID.class));
        });
        return insertedByKey;
    }

    public Map<String, ExistingEventSnapshot> findExistingByKeys(UUID organizationId, List<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return Map.of();
        }
        String[] keyArray = keys.toArray(String[]::new);
        Map<String, ExistingEventSnapshot> snapshots = new HashMap<>(keys.size() * 2);
        jdbcTemplate.query(con -> {
            PreparedStatement ps = con.prepareStatement(LOOKUP_CONFLICTS_SQL);
            ps.setObject(1, organizationId);
            ps.setArray(2, con.createArrayOf("varchar", keyArray));
            return ps;
        }, rs -> {
            String key = rs.getString("idempotency_key");
            snapshots.put(key, new ExistingEventSnapshot(
                    rs.getObject("id", UUID.class),
                    key,
                    rs.getString("payload_hash"),
                    LateArrivalStatus.valueOf(rs.getString("late_arrival_status")),
                    ProcessingStatus.valueOf(rs.getString("processing_status"))
            ));
        });
        return snapshots;
    }

    public record UsageEventInsertRow(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID metricId,
            String metricCodeSnapshot,
            UUID batchId,
            BigDecimal quantity,
            Instant eventTimestamp,
            Instant ingestedAt,
            String idempotencyKey,
            String payloadHash,
            String propertiesJson,
            LateArrivalStatus lateArrivalStatus,
            ProcessingStatus processingStatus,
            int schemaVersion,
            Instant createdAt
    ) {
    }

    public record ExistingEventSnapshot(
            UUID eventId,
            String idempotencyKey,
            String payloadHash,
            LateArrivalStatus lateArrivalStatus,
            ProcessingStatus processingStatus
    ) {
    }
}

