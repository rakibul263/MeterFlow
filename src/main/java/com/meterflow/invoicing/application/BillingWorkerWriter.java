package com.meterflow.invoicing.application;

import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemEntity;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Spring Batch {@link ItemWriter} persisting successful {@link BillingRunItemEntity} outcomes
 * within the chunk transaction.
 */
@Component
public class BillingWorkerWriter implements ItemWriter<BillingWorkerProcessor.ProcessedBillingItem> {

    private final BillingRunItemJpaRepository itemRepository;
    private final ClockProvider clockProvider;

    public BillingWorkerWriter(BillingRunItemJpaRepository itemRepository, ClockProvider clockProvider) {
        this.itemRepository = itemRepository;
        this.clockProvider = clockProvider;
    }

    @Override
    public void write(Chunk<? extends BillingWorkerProcessor.ProcessedBillingItem> chunk) {
        if (chunk.isEmpty()) {
            return;
        }
        Instant now = clockProvider.now();
        List<UUID> itemIds = chunk.getItems().stream()
                .map(BillingWorkerProcessor.ProcessedBillingItem::itemId)
                .toList();

        Map<UUID, BillingRunItemEntity> byId = itemRepository.findAllById(itemIds).stream()
                .collect(Collectors.toMap(BillingRunItemEntity::getId, Function.identity()));

        for (BillingWorkerProcessor.ProcessedBillingItem processed : chunk.getItems()) {
            BillingRunItemEntity entity = byId.get(processed.itemId());
            if (entity != null) {
                entity.markSucceeded(processed.invoiceId(), now);
            }
        }
        itemRepository.saveAll(byId.values());
    }
}
