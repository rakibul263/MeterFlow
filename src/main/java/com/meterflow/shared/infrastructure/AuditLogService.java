package com.meterflow.shared.infrastructure;

import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.logging.CorrelationIdContext;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persistent immutable audit recorder writing security and governance events to PostgreSQL.
 */
@Service
public class AuditLogService implements AuditRecorder {

    private final AuditLogJpaRepository repository;
    private final ClockProvider clockProvider;

    public AuditLogService(AuditLogJpaRepository repository, ClockProvider clockProvider) {
        this.repository = repository;
        this.clockProvider = clockProvider;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void record(AuditEventCommand command) {
        persist(command);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordIndependent(AuditEventCommand command) {
        persist(command);
    }

    private void persist(AuditEventCommand command) {
        AuditLogEntity entity = new AuditLogEntity(
                UuidV7Generator.next(),
                command.actorUserId(),
                command.actorRole() != null ? command.actorRole() : "ANONYMOUS",
                command.organizationId(),
                command.action(),
                command.entityType(),
                command.entityId(),
                command.metadata(),
                command.ipAddress(),
                MDC.get(CorrelationIdContext.CORRELATION_ID_MDC_KEY),
                clockProvider.now()
        );
        repository.save(entity);
    }
}
