package com.meterflow.shared.api;

/**
 * Cross-module contract for persisting immutable audit log entries.
 */
public interface AuditRecorder {

    /**
     * Records an audit event inside the caller's active transaction.
     */
    void record(AuditEventCommand command);

    /**
     * Records a security audit event in an independent transaction so failed auth attempts persist.
     */
    void recordIndependent(AuditEventCommand command);
}
