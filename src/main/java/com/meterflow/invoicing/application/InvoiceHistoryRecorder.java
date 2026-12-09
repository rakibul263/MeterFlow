package com.meterflow.invoicing.application;

import com.meterflow.invoicing.api.InvoiceHistoryEventType;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceHistoryEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceHistoryJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.UuidV7Generator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Append-only writer for immutable {@code invoice_history} audit entries.
 */
@Service
public class InvoiceHistoryRecorder {

    private final InvoiceHistoryJpaRepository historyRepository;
    private final ClockProvider clockProvider;

    public InvoiceHistoryRecorder(InvoiceHistoryJpaRepository historyRepository, ClockProvider clockProvider) {
        this.historyRepository = historyRepository;
        this.clockProvider = clockProvider;
    }

    public void record(
            UUID organizationId,
            UUID invoiceId,
            InvoiceHistoryEventType eventType,
            InvoiceStatus fromStatus,
            InvoiceStatus toStatus,
            UUID actorUserId,
            String actorIdentity,
            String reason,
            Map<String, Object> metadata
    ) {
        Instant now = clockProvider.now();
        Map<String, Object> safeMeta = metadata == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));

        historyRepository.save(new InvoiceHistoryEntity(
                UuidV7Generator.next(),
                organizationId,
                invoiceId,
                eventType,
                fromStatus,
                toStatus,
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
            UUID invoiceId,
            InvoiceStatus currentStatus,
            UUID actorUserId,
            String actorIdentity,
            String attemptedOperation,
            String failureReason
    ) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("attemptedOperation", attemptedOperation);
        record(
                organizationId,
                invoiceId,
                InvoiceHistoryEventType.OPERATION_FAILED,
                currentStatus,
                currentStatus,
                actorUserId,
                actorIdentity,
                failureReason,
                meta
        );
    }
}
