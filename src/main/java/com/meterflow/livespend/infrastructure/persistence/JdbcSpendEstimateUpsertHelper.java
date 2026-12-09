package com.meterflow.livespend.infrastructure.persistence;

import com.meterflow.shared.domain.CurrencyCode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Concurrency-safe initializer inserting an initial {@code spend_estimates} row via
 * PostgreSQL {@code ON CONFLICT DO NOTHING} so simultaneous cold cache misses never collide.
 */
@Component
public class JdbcSpendEstimateUpsertHelper {

    private static final String ENSURE_SQL = """
            INSERT INTO spend_estimates (
                id, organization_id, customer_id, subscription_id, subscription_period_id,
                pricing_plan_id, pricing_plan_version_id, plan_code, plan_name, version_number,
                currency, billing_period_start, billing_period_end,
                estimated_recurring_charges, estimated_usage_charges, estimated_package_charges,
                estimated_commitment_impact, estimated_proration_amount, estimated_pre_tax_amount,
                estimated_tax_amount, estimated_total_before_credits, eligible_credit_balance,
                estimated_credit_offset, estimated_amount_due, tax_determined, estimate_notice,
                metric_breakdown_json, tax_breakdown_json, needs_refresh, dirty_since,
                last_calculated_at, refresh_failure_count, version, created_at, updated_at
            ) VALUES (
                ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, TRUE, ?,
                '[]'::jsonb, '[]'::jsonb, TRUE, ?, ?, 0, 0, ?, ?
            )
            ON CONFLICT (subscription_id, subscription_period_id) DO NOTHING
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcSpendEstimateUpsertHelper(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void ensureRowExists(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID subscriptionId,
            UUID subscriptionPeriodId,
            UUID pricingPlanId,
            UUID pricingPlanVersionId,
            String planCode,
            String planName,
            int versionNumber,
            CurrencyCode currency,
            Instant billingPeriodStart,
            Instant billingPeriodEnd,
            String estimateNotice,
            Instant now
    ) {
        OffsetDateTime utcNow = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        jdbcTemplate.update(
                ENSURE_SQL,
                id,
                organizationId,
                customerId,
                subscriptionId,
                subscriptionPeriodId,
                pricingPlanId,
                pricingPlanVersionId,
                planCode,
                planName,
                versionNumber,
                currency.name(),
                OffsetDateTime.ofInstant(billingPeriodStart, ZoneOffset.UTC),
                OffsetDateTime.ofInstant(billingPeriodEnd, ZoneOffset.UTC),
                estimateNotice,
                utcNow,
                utcNow,
                utcNow,
                utcNow
        );
    }
}
