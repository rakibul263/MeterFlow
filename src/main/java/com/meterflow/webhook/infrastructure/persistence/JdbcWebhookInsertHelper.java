package com.meterflow.webhook.infrastructure.persistence;

import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.webhook.api.WebhookEventType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

/**
 * Atomic PostgreSQL {@code ON CONFLICT DO NOTHING} persistence helper for immutable
 * {@code webhook_events} and unique {@code (webhook_event_id, webhook_endpoint_id)}
 * {@code webhook_deliveries} rows.
 */
@Component
public class JdbcWebhookInsertHelper {

    private static final String INSERT_EVENT_SQL = """
            INSERT INTO webhook_events (
                id, organization_id, customer_id, source_event_id, event_type,
                api_version, resource_id, raw_payload, payload, occurred_at, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?)
            ON CONFLICT (organization_id, source_event_id, event_type) DO NOTHING
            RETURNING id
            """;

    private static final String INSERT_DELIVERY_SQL = """
            INSERT INTO webhook_deliveries (
                id, organization_id, webhook_event_id, webhook_endpoint_id, signing_secret_id,
                event_type, status, attempt_count, next_retry_at, version, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, 'PENDING', 0, ?, 0, ?, ?)
            ON CONFLICT (webhook_event_id, webhook_endpoint_id) DO NOTHING
            RETURNING id
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcWebhookInsertHelper(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<UUID> tryInsertWebhookEvent(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID sourceEventId,
            WebhookEventType eventType,
            String apiVersion,
            UUID resourceId,
            String rawPayload,
            Instant occurredAt,
            Instant now
    ) {
        OffsetDateTime occTs = OffsetDateTime.ofInstant(occurredAt, ZoneOffset.UTC);
        OffsetDateTime createdTs = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        var ids = jdbcTemplate.query(
                INSERT_EVENT_SQL,
                (rs, rowNum) -> rs.getObject("id", UUID.class),
                id,
                organizationId,
                customerId,
                sourceEventId,
                eventType.wireName(),
                apiVersion,
                resourceId,
                rawPayload,
                rawPayload,
                occTs,
                createdTs
        );
        return ids.isEmpty() ? Optional.empty() : Optional.of(ids.get(0));
    }

    public Optional<UUID> tryInsertWebhookDelivery(
            UUID organizationId,
            UUID webhookEventId,
            UUID webhookEndpointId,
            UUID signingSecretId,
            WebhookEventType eventType,
            Instant nextRetryAt,
            Instant now
    ) {
        OffsetDateTime ts = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        OffsetDateTime due = OffsetDateTime.ofInstant(nextRetryAt != null ? nextRetryAt : now, ZoneOffset.UTC);
        var ids = jdbcTemplate.query(
                INSERT_DELIVERY_SQL,
                (rs, rowNum) -> rs.getObject("id", UUID.class),
                UuidV7Generator.next(),
                organizationId,
                webhookEventId,
                webhookEndpointId,
                signingSecretId,
                eventType.wireName(),
                due,
                ts,
                ts
        );
        return ids.isEmpty() ? Optional.empty() : Optional.of(ids.get(0));
    }
}
