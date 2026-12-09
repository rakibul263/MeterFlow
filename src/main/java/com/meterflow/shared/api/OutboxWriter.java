package com.meterflow.shared.api;

import java.util.List;

/**
 * Durable transactional outbox writer persisting integration messages atomically with domain writes.
 */
public interface OutboxWriter {

    void enqueue(OutboxCommand command);

    void enqueueAll(List<OutboxCommand> commands);
}

