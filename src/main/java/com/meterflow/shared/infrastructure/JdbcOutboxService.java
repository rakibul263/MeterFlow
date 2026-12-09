package com.meterflow.shared.infrastructure;

import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.OutboxCommand;
import com.meterflow.shared.api.OutboxRecord;
import com.meterflow.shared.api.OutboxRelayStore;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.logging.CorrelationIdContext;
import org.slf4j.MDC;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * High-throughput JDBC implementation of the PostgreSQL transactional outbox.
 */
@Service
public class JdbcOutboxService implements OutboxWriter, OutboxRelayStore {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private static final String INSERT_SQL = """
            INSERT INTO outbox_events (
                id, aggregate_type, aggregate_id, event_type, payload,
                correlation_id, status, retry_count, next_attempt_at, created_at
            ) VALUES (?, ?, ?, ?, ?::jsonb, ?, 'PENDING', 0, ?, ?)
            """;

    private static final String CLAIM_SQL = """
            WITH claimed AS (
                SELECT id
                FROM outbox_events
                WHERE aggregate_type = ?
                  AND status = 'PENDING'
                  AND next_attempt_at <= ?
                ORDER BY next_attempt_at ASC, id ASC
                FOR UPDATE SKIP LOCKED
                LIMIT ?
            )
            UPDATE outbox_events o
            SET status = 'PROCESSING'
            FROM claimed
            WHERE o.id = claimed.id
            RETURNING o.id, o.aggregate_type, o.aggregate_id, o.event_type,
                      o.payload::text, o.correlation_id, o.retry_count, o.created_at
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final ClockProvider clockProvider;

    public JdbcOutboxService(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            ClockProvider clockProvider
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.clockProvider = clockProvider;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void enqueue(OutboxCommand command) {
        enqueueAll(List.of(command));
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void enqueueAll(List<OutboxCommand> commands) {
        if (commands == null || commands.isEmpty()) {
            return;
        }
        Instant now = clockProvider.now();
        OffsetDateTime utcNow = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        String correlationId = MDC.get(CorrelationIdContext.CORRELATION_ID_MDC_KEY);

        jdbcTemplate.batchUpdate(INSERT_SQL, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                OutboxCommand cmd = commands.get(i);
                ps.setObject(1, UuidV7Generator.next());
                ps.setString(2, cmd.aggregateType());
                ps.setObject(3, cmd.aggregateId());
                ps.setString(4, cmd.eventType());
                ps.setString(5, serializePayload(cmd.payload()));
                if (correlationId != null) {
                    ps.setString(6, correlationId);
                } else {
                    ps.setNull(6, Types.VARCHAR);
                }
                ps.setObject(7, utcNow);
                ps.setObject(8, utcNow);
            }

            @Override
            public int getBatchSize() {
                return commands.size();
            }
        });
    }

    @Override
    @Transactional
    public List<OutboxRecord> claimPending(String aggregateType, int batchSize) {
        int clamped = Math.min(Math.max(1, batchSize), 500);
        OffsetDateTime utcNow = OffsetDateTime.ofInstant(clockProvider.now(), ZoneOffset.UTC);

        return jdbcTemplate.query(
                CLAIM_SQL,
                (rs, rowNum) -> {
                    OffsetDateTime createdOd = rs.getObject("created_at", OffsetDateTime.class);
                    return new OutboxRecord(
                            rs.getObject("id", UUID.class),
                            rs.getString("aggregate_type"),
                            rs.getObject("aggregate_id", UUID.class),
                            rs.getString("event_type"),
                            deserializePayload(rs.getString("payload")),
                            rs.getString("correlation_id"),
                            rs.getInt("retry_count"),
                            createdOd != null ? createdOd.toInstant() : Instant.now()
                    );
                },
                aggregateType,
                utcNow,
                clamped
        );
    }

    @Override
    @Transactional
    public void markPublished(UUID outboxId) {
        OffsetDateTime utcNow = OffsetDateTime.ofInstant(clockProvider.now(), ZoneOffset.UTC);
        jdbcTemplate.update(
                "UPDATE outbox_events SET status = 'PUBLISHED', published_at = ? WHERE id = ?",
                utcNow,
                outboxId
        );
    }

    @Override
    @Transactional
    public void markFailed(UUID outboxId, int nextRetryCount, Instant nextAttemptAt, boolean deadLetter) {
        String nextStatus = deadLetter ? OutboxStatus.DEAD_LETTER.name() : OutboxStatus.PENDING.name();
        OffsetDateTime retryAt = OffsetDateTime.ofInstant(nextAttemptAt, ZoneOffset.UTC);
        jdbcTemplate.update(
                "UPDATE outbox_events SET status = ?, retry_count = ?, next_attempt_at = ? WHERE id = ?",
                nextStatus,
                nextRetryCount,
                retryAt,
                outboxId
        );
    }

    @Override
    @Transactional(readOnly = true)
    public long countByStatus(String aggregateType, String status) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_type = ? AND status = ?",
                Long.class,
                aggregateType,
                status
        );
        return count != null ? count : 0L;
    }

    private String serializePayload(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload != null ? payload : Map.of());
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize outbox payload", ex);
        }
    }

    private Map<String, Object> deserializePayload(String json) {
        try {
            if (json == null || json.isBlank()) {
                return Map.of();
            }
            return objectMapper.readValue(json, MAP_TYPE);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize outbox payload", ex);
        }
    }
}

