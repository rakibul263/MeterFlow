package com.meterflow.invoicing.application;

import com.meterflow.invoicing.api.BillingRunItemStatus;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemEntity;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemJpaRepository;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.infrastructure.item.ItemProcessor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Spring Batch {@link ItemProcessor} transforming a staged {@link BillingRunItemEntity}
 * into an idempotent drafted/finalized invoice via {@link SubscriptionPeriodBillingCoordinator}.
 */
@Component
@StepScope
public class BillingWorkerProcessor implements ItemProcessor<UUID, BillingWorkerProcessor.ProcessedBillingItem> {

    private final boolean autoFinalize;
    private final UUID actorUserId;
    private final String actorIdentity;
    private final BillingRunItemJpaRepository itemRepository;
    private final SubscriptionPeriodBillingCoordinator coordinator;

    public BillingWorkerProcessor(
            @Value("#{jobParameters['autoFinalize'] ?: 'false'}") String autoFinalizeRaw,
            @Value("#{jobParameters['actorUserId']}") String actorUserIdRaw,
            @Value("#{jobParameters['actorIdentity'] ?: 'SYSTEM'}") String actorIdentity,
            BillingRunItemJpaRepository itemRepository,
            SubscriptionPeriodBillingCoordinator coordinator
    ) {
        this.autoFinalize = Boolean.parseBoolean(autoFinalizeRaw);
        this.actorUserId = (actorUserIdRaw == null || actorUserIdRaw.isBlank()) ? null : UUID.fromString(actorUserIdRaw);
        this.actorIdentity = actorIdentity;
        this.itemRepository = itemRepository;
        this.coordinator = coordinator;
    }

    @Override
    public ProcessedBillingItem process(UUID itemId) {
        BillingRunItemEntity item = itemRepository.findById(itemId)
                .orElseThrow(() -> new IllegalStateException("BillingRunItem not found: " + itemId));

        if (item.getStatus() == BillingRunItemStatus.SUCCEEDED) {
            return null;
        }

        var outcome = coordinator.processBillingItem(item, autoFinalize, actorUserId, actorIdentity);
        return new ProcessedBillingItem(item.getId(), outcome.invoiceId());
    }

    public record ProcessedBillingItem(UUID itemId, UUID invoiceId) {
    }
}
