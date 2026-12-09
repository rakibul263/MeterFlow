package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.domain.CreditNoteNumber;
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
 * Concurrency-safe PostgreSQL sequential credit note allocator using
 * {@code INSERT ... ON CONFLICT DO UPDATE ... RETURNING} on {@code credit_note_sequences}.
 */
@Component
public class JdbcCreditNoteNumberAllocator {

    private static final String NEXT_SEQ_SQL = """
            INSERT INTO credit_note_sequences (organization_id, sequence_year, last_value, updated_at)
            VALUES (?, ?, 1, ?)
            ON CONFLICT (organization_id, sequence_year)
            DO UPDATE SET
                last_value = credit_note_sequences.last_value + 1,
                updated_at = EXCLUDED.updated_at
            RETURNING last_value
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ClockProvider clockProvider;

    public JdbcCreditNoteNumberAllocator(JdbcTemplate jdbcTemplate, ClockProvider clockProvider) {
        this.jdbcTemplate = jdbcTemplate;
        this.clockProvider = clockProvider;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public CreditNoteNumber allocateNext(UUID organizationId, String prefix, Instant referenceTimestamp) {
        Objects.requireNonNull(organizationId, "organizationId is required");
        Instant ts = referenceTimestamp != null ? referenceTimestamp : clockProvider.now();
        int year = ZonedDateTime.ofInstant(ts, ZoneOffset.UTC).getYear();
        Long nextVal = jdbcTemplate.queryForObject(
                NEXT_SEQ_SQL,
                Long.class,
                organizationId,
                year,
                Timestamp.from(clockProvider.now())
        );
        if (nextVal == null || nextVal < 1L) {
            throw new IllegalStateException("Failed allocating sequential credit note number for organization=" + organizationId);
        }
        return CreditNoteNumber.format(prefix, year, nextVal);
    }
}
