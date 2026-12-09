package com.meterflow.notification.infrastructure.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Idempotent PostgreSQL insert helper ensuring domain-event retries never create duplicate in-app notifications.
 */
@Component
public class JdbcNotificationInsertHelper {

    private static final String INSERT_SQL = """
            INSERT INTO notifications (
                id, organization_id, customer_id, source_event_id, event_type,
                channel, title, message, payload, status, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, 'UNREAD', ?)
            ON CONFLICT (organization_id, source_event_id, channel) DO NOTHING
            RETURNING id
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public JdbcNotificationInsertHelper(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public Optional<UUID> tryInsertInAppNotification(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID sourceEventId,
            String eventType,
            String title,
            String message,
            Map<String, Object> payload,
            Instant createdAt
    ) {
        String json;
        try {
            json = objectMapper.writeValueAsString(payload != null ? payload : Map.of());
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize notification payload", ex);
        }
        var inserted = jdbcTemplate.query(
                INSERT_SQL,
                (rs, rowNum) -> rs.getObject("id", UUID.class),
                id,
                organizationId,
                customerId,
                sourceEventId,
                eventType,
                "IN_APP",
                title,
                message,
                json,
                OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC)
        );
        return inserted.isEmpty() ? Optional.empty() : Optional.of(inserted.get(0));
    }
}
