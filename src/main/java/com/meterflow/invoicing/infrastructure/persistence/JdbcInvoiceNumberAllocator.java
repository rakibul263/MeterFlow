package com.meterflow.invoicing.infrastructure.persistence;

import com.meterflow.invoicing.domain.InvoiceNumber;
import com.meterflow.shared.api.ClockProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Concurrency-safe PostgreSQL atomic invoice number allocator using
 * {@code INSERT ... ON CONFLICT DO UPDATE ... RETURNING} on {@code invoice_sequences}.
 */
@Component
public class JdbcInvoiceNumberAllocator {

    private static final String NEXT_SEQUENCE_SQL = """
            INSERT INTO invoice_sequences (organization_id, sequence_year, last_value, updated_at)
            VALUES (?, ?, 1, ?)
            ON CONFLICT (organization_id, sequence_year)
            DO UPDATE SET
                last_value = invoice_sequences.last_value + 1,
                updated_at = EXCLUDED.updated_at
            RETURNING last_value
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ClockProvider clockProvider;

    public JdbcInvoiceNumberAllocator(JdbcTemplate jdbcTemplate, ClockProvider clockProvider) {
        this.jdbcTemplate = jdbcTemplate;
        this.clockProvider = clockProvider;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public InvoiceNumber allocateNext(UUID organizationId, String prefix, Instant referenceTimestamp) {
        Objects.requireNonNull(organizationId, "organizationId is required");
        Instant ts = referenceTimestamp != null ? referenceTimestamp : clockProvider.now();
        int year = ZonedDateTime.ofInstant(ts, ZoneOffset.UTC).getYear();
        Long nextVal = jdbcTemplate.queryForObject(
                NEXT_SEQUENCE_SQL,
                Long.class,
                organizationId,
                year,
                Timestamp.from(clockProvider.now())
        );
        if (nextVal == null || nextVal < 1L) {
            throw new IllegalStateException("Failed allocating sequential invoice number for organization=" + organizationId);
        }
        return InvoiceNumber.format(prefix, year, nextVal);
    }
}
