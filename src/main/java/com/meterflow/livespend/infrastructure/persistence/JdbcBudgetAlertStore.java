package com.meterflow.livespend.infrastructure.persistence;

import com.meterflow.livespend.api.AlertDeliveryStatus;
import com.meterflow.shared.domain.CurrencyCode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

/**
 * PostgreSQL atomic alert deduplication store using {@code ON CONFLICT DO NOTHING RETURNING id}
 * so concurrent threshold evaluations never duplicate alerts or poison active transactions.
 */
@Component
public class JdbcBudgetAlertStore {

    private static final String INSERT_DEDUP_SQL = """
            INSERT INTO budget_threshold_alerts (
                id, organization_id, customer_id, budget_id, subscription_id, metric_id,
                billing_period_key, period_start, period_end, threshold_percent,
                consumed_amount, budget_amount, consumption_percent, currency,
                delivery_status, outbox_event_id, triggered_at, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (budget_id, billing_period_key, threshold_percent) DO NOTHING
            RETURNING id
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcBudgetAlertStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<UUID> tryInsertAlert(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID budgetId,
            UUID subscriptionId,
            UUID metricId,
            String billingPeriodKey,
            Instant periodStart,
            Instant periodEnd,
            int thresholdPercent,
            BigDecimal consumedAmount,
            BigDecimal budgetAmount,
            BigDecimal consumptionPercent,
            CurrencyCode currency,
            AlertDeliveryStatus deliveryStatus,
            UUID outboxEventId,
            Instant triggeredAt
    ) {
        var ids = jdbcTemplate.query(
                INSERT_DEDUP_SQL,
                (rs, rowNum) -> rs.getObject("id", UUID.class),
                id,
                organizationId,
                customerId,
                budgetId,
                subscriptionId,
                metricId,
                billingPeriodKey,
                OffsetDateTime.ofInstant(periodStart, ZoneOffset.UTC),
                OffsetDateTime.ofInstant(periodEnd, ZoneOffset.UTC),
                thresholdPercent,
                consumedAmount,
                budgetAmount,
                consumptionPercent,
                currency.name(),
                deliveryStatus.name(),
                outboxEventId,
                OffsetDateTime.ofInstant(triggeredAt, ZoneOffset.UTC),
                OffsetDateTime.ofInstant(triggeredAt, ZoneOffset.UTC)
        );
        return ids.isEmpty() ? Optional.empty() : Optional.of(ids.get(0));
    }

    public void markDeliveryStatus(UUID alertId, AlertDeliveryStatus status, UUID outboxEventId) {
        jdbcTemplate.update(
                "UPDATE budget_threshold_alerts SET delivery_status = ?, outbox_event_id = COALESCE(?, outbox_event_id) WHERE id = ?",
                status.name(),
                outboxEventId,
                alertId
        );
    }
}
