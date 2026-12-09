package com.meterflow.shared.api;

import java.time.Duration;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Reusable ACID command idempotency service backed by {@code idempotency_records}.
 */
public interface CommandIdempotencyApi {

    <T> IdempotentExecution<T> execute(
            String scopeType,
            UUID scopeId,
            String idempotencyKey,
            Object canonicalRequestPayload,
            int successStatus,
            Class<T> responseType,
            Duration ttl,
            Supplier<T> command
    );

    record IdempotentExecution<T>(T response, boolean replayed, int status) {
    }
}
