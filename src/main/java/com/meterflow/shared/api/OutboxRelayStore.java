package com.meterflow.shared.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Outbox polling, locking, and delivery state transitions exposed to domain relay workers.
 */
public interface OutboxRelayStore {

    List<OutboxRecord> claimPending(String aggregateType, int batchSize);

    void markPublished(UUID outboxId);

    void markFailed(UUID outboxId, int nextRetryCount, Instant nextAttemptAt, boolean deadLetter);

    long countByStatus(String aggregateType, String status);

    default long countPending(String aggregateType) {
        return countByStatus(aggregateType, "PENDING");
    }
}
