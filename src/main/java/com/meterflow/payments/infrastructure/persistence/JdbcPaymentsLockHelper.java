package com.meterflow.payments.infrastructure.persistence;

import com.meterflow.shared.api.UuidV7Generator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Atomic PostgreSQL initialization helpers using {@code ON CONFLICT DO NOTHING}
 * to prevent duplicate-key race failures on first customer or invoice initialization.
 */
@Component
public class JdbcPaymentsLockHelper {

    private static final String ENSURE_CUSTOMER_ACCOUNT_SQL = """
            INSERT INTO customer_payment_accounts (
                id, organization_id, customer_id, payment_status, active_dunning_count,
                manual_suspension_hold, version, created_at, updated_at
            ) VALUES (?, ?, ?, 'ACTIVE', 0, FALSE, 0, ?, ?)
            ON CONFLICT (organization_id, customer_id) DO NOTHING
            """;

    private static final String ENSURE_INVOICE_STATUS_SQL = """
            INSERT INTO invoice_payment_statuses (
                invoice_id, organization_id, customer_id, subscription_id, currency,
                invoice_grand_total, net_payable_after_credits, settled_paid_amount,
                outstanding_amount, payment_status, due_date, version, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, 0, ?, ?)
            ON CONFLICT (invoice_id) DO NOTHING
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcPaymentsLockHelper(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void ensureCustomerPaymentAccountExists(UUID organizationId, UUID customerId, Instant now) {
        OffsetDateTime ts = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        jdbcTemplate.update(
                ENSURE_CUSTOMER_ACCOUNT_SQL,
                UuidV7Generator.next(),
                organizationId,
                customerId,
                ts,
                ts
        );
    }

    public void ensureInvoicePaymentStatusExists(
            UUID invoiceId,
            UUID organizationId,
            UUID customerId,
            UUID subscriptionId,
            String currency,
            BigDecimal invoiceGrandTotal,
            BigDecimal netPayableAfterCredits,
            String initialStatus,
            Instant dueDate,
            Instant now
    ) {
        OffsetDateTime ts = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        OffsetDateTime due = OffsetDateTime.ofInstant(dueDate, ZoneOffset.UTC);
        jdbcTemplate.update(
                ENSURE_INVOICE_STATUS_SQL,
                invoiceId,
                organizationId,
                customerId,
                subscriptionId,
                currency,
                invoiceGrandTotal,
                netPayableAfterCredits,
                netPayableAfterCredits,
                initialStatus,
                due,
                ts,
                ts
        );
    }
}
