package com.meterflow.subscription.application;

import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.subscription.api.SubscriptionHistoryEventType;
import com.meterflow.subscription.api.SubscriptionStatus;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionHistoryEntity;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionHistoryJpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Append-only writer for immutable {@code subscription_history} audit entries.
 */
@Service
public class SubscriptionHistoryRecorder {

    private final SubscriptionHistoryJpaRepository historyRepository;
    private final ClockProvider clockProvider;

    public SubscriptionHistoryRecorder(
            SubscriptionHistoryJpaRepository historyRepository,
            ClockProvider clockProvider
    ) {
        this.historyRepository = historyRepository;
        this.clockProvider = clockProvider;
    }

    public void record(
            UUID organizationId,
            UUID subscriptionId,
            SubscriptionHistoryEventType eventType,
            SubscriptionStatus fromStatus,
            SubscriptionStatus toStatus,
            UUID fromPlanVersionId,
            UUID toPlanVersionId,
            Instant effectiveAt,
            UUID actorUserId,
            String actorIdentity,
            String reason,
            Map<String, Object> metadata
    ) {
        Instant now = clockProvider.now();
        Map<String, Object> safeMeta = metadata == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));

        historyRepository.save(new SubscriptionHistoryEntity(
                UuidV7Generator.next(),
                organizationId,
                subscriptionId,
                eventType,
                fromStatus,
                toStatus,
                fromPlanVersionId,
                toPlanVersionId,
                effectiveAt != null ? effectiveAt : now,
                actorUserId,
                actorIdentity != null ? actorIdentity : "SYSTEM",
                reason,
                safeMeta,
                now
        ));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailedOperationRequiresNew(
            UUID organizationId,
            UUID subscriptionId,
            SubscriptionStatus currentStatus,
            UUID currentPlanVersionId,
            UUID actorUserId,
            String actorIdentity,
            String attemptedOperation,
            String failureReason
    ) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("attemptedOperation", attemptedOperation);
        record(
                organizationId,
                subscriptionId,
                SubscriptionHistoryEventType.OPERATION_FAILED,
                currentStatus,
                currentStatus,
                currentPlanVersionId,
                currentPlanVersionId,
                clockProvider.now(),
                actorUserId,
                actorIdentity,
                failureReason,
                meta
        );
    }
}
