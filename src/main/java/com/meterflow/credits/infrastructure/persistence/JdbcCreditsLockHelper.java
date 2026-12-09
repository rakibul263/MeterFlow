package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.domain.CurrencyCode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/**
 * Concurrency-safe PostgreSQL row initializer using {@code ON CONFLICT DO NOTHING} prior to
 * JPA pessimistic row locks, eliminating first-write duplicate-key race exceptions.
 */
@Component
public class JdbcCreditsLockHelper {

    private static final String ENSURE_ACCOUNT_SQL = """
            INSERT INTO credit_accounts (
                id, organization_id, customer_id, currency, status,
                available_balance_amount, granted_total_amount, purchased_total_amount,
                applied_total_amount, reversed_total_amount, expired_total_amount,
                adjusted_total_amount, version, created_at, updated_at
            ) VALUES (?, ?, ?, ?, 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, 0, ?, ?)
            ON CONFLICT (organization_id, customer_id, currency) DO NOTHING
            """;

    private static final String ENSURE_INVOICE_SUMMARY_SQL = """
            INSERT INTO invoice_credit_summaries (
                invoice_id, organization_id, customer_id, currency,
                invoice_subtotal, invoice_tax_total, invoice_grand_total,
                applied_credit_total, credit_note_subtotal, credit_note_tax,
                credit_note_total, receivable_reduction_cn_total, version, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, 0, 0, 0, 0, 0, 0, ?)
            ON CONFLICT (invoice_id) DO NOTHING
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ClockProvider clockProvider;

    public JdbcCreditsLockHelper(JdbcTemplate jdbcTemplate, ClockProvider clockProvider) {
        this.jdbcTemplate = jdbcTemplate;
        this.clockProvider = clockProvider;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void ensureCreditAccountExists(UUID organizationId, UUID customerId, CurrencyCode currency) {
        Timestamp ts = Timestamp.from(clockProvider.now());
        jdbcTemplate.update(
                ENSURE_ACCOUNT_SQL,
                UuidV7Generator.next(),
                organizationId,
                customerId,
                currency.name(),
                ts,
                ts
        );
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void ensureInvoiceSummaryExists(InvoiceResponse invoice) {
        Timestamp ts = Timestamp.from(clockProvider.now());
        jdbcTemplate.update(
                ENSURE_INVOICE_SUMMARY_SQL,
                invoice.id(),
                invoice.organizationId(),
                invoice.customerId(),
                invoice.currency().name(),
                invoice.subtotalAmount(),
                invoice.taxTotalAmount(),
                invoice.grandTotalAmount(),
                ts
        );
    }
}
