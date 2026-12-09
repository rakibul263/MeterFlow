package com.meterflow.invoicing.application;

import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Persists single-item billing failure metadata inside an isolated {@code REQUIRES_NEW}
 * transaction so chunk rollbacks during Spring Batch skip handling never erase error audit state.
 */
@Service
public class BillingItemStatusRecorder {

    private final BillingRunItemJpaRepository itemRepository;
    private final ClockProvider clockProvider;
    private final BillingMetrics metrics;

    public BillingItemStatusRecorder(
            BillingRunItemJpaRepository itemRepository,
            ClockProvider clockProvider,
            BillingMetrics metrics
    ) {
        this.itemRepository = itemRepository;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markItemFailedRequiresNew(UUID billingRunItemId, String errorCode, String errorMessage) {
        itemRepository.findById(billingRunItemId).ifPresent(item -> {
            item.markFailed(errorCode, errorMessage, clockProvider.now());
            itemRepository.save(item);
        });
        metrics.recordSubscriptionFailed();
    }
}
