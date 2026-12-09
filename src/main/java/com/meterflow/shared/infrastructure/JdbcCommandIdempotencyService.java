package com.meterflow.shared.infrastructure;

import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CommandIdempotencyApi;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.exception.InfrastructureErrorCode;
import com.meterflow.shared.exception.MeterFlowException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * PostgreSQL-backed command idempotency executor serializing duplicate client retries
 * with advisory locks, SHA-256 request hashes, and JSONB response replay.
 */
@Service
public class JdbcCommandIdempotencyService implements CommandIdempotencyApi {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final ClockProvider clockProvider;

    public JdbcCommandIdempotencyService(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            ClockProvider clockProvider
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.clockProvider = clockProvider;
    }

    @Override
    @Transactional
    public <T> IdempotentExecution<T> execute(
            String scopeType,
            UUID scopeId,
            String idempotencyKey,
            Object canonicalRequestPayload,
            int successStatus,
            Class<T> responseType,
            Duration ttl,
            Supplier<T> command
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return new IdempotentExecution<>(command.get(), false, successStatus);
        }
        String key = idempotencyKey.trim();
        if (key.length() > 128) {
            throw new IllegalArgumentException("Idempotency-Key must not exceed 128 characters.");
        }

        String requestHash = hashPayload(canonicalRequestPayload);
        jdbcTemplate.queryForObject(
                "SELECT pg_advisory_xact_lock(hashtext(?))",
                Object.class,
                scopeType + ":" + scopeId + ":" + key
        );

        List<StoredRow> existing = jdbcTemplate.query(
                """
                SELECT request_hash, response_status, response_snapshot::text
                FROM idempotency_records
                WHERE scope_type = ? AND scope_id = ? AND idempotency_key = ?
                """,
                (rs, rowNum) -> new StoredRow(
                        rs.getString(1),
                        rs.getInt(2),
                        rs.getString(3)
                ),
                scopeType,
                scopeId,
                key
        );

        if (!existing.isEmpty()) {
            StoredRow row = existing.get(0);
            if (!requestHash.equals(row.requestHash())) {
                throw new CommandIdempotencyConflictException(
                        "Idempotency-Key '" + key + "' was already used with a different request payload."
                );
            }
            try {
                T replayed = objectMapper.readValue(row.responseJson(), responseType);
                return new IdempotentExecution<>(replayed, true, row.responseStatus());
            } catch (Exception ex) {
                throw new IllegalStateException("Failed deserializing cached idempotency snapshot", ex);
            }
        }

        T computed = command.get();
        Instant now = clockProvider.now();
        Instant expiresAt = now.plus(ttl != null ? ttl : Duration.ofDays(30));
        try {
            String responseJson = objectMapper.writeValueAsString(computed);
            jdbcTemplate.update(
                    """
                    INSERT INTO idempotency_records (
                        id, scope_type, scope_id, idempotency_key,
                        request_hash, response_status, response_snapshot,
                        created_at, expires_at
                    ) VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?)
                    """,
                    UuidV7Generator.next(),
                    scopeType,
                    scopeId,
                    key,
                    requestHash,
                    successStatus,
                    responseJson,
                    Timestamp.from(now),
                    Timestamp.from(expiresAt)
            );
        } catch (Exception ex) {
            throw new IllegalStateException("Failed persisting command idempotency snapshot", ex);
        }
        return new IdempotentExecution<>(computed, false, successStatus);
    }

    private String hashPayload(Object payload) {
        try {
            String json = objectMapper.writeValueAsString(payload != null ? payload : "");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(json.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed hashing idempotent command payload", ex);
        }
    }

    private record StoredRow(String requestHash, int responseStatus, String responseJson) {
    }

    public static final class CommandIdempotencyConflictException extends MeterFlowException {
        public CommandIdempotencyConflictException(String message) {
            super(InfrastructureErrorCode.IDEMPOTENCY_CONFLICT, message);
        }
    }
}
