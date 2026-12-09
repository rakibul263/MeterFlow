package com.meterflow.invoicing.application;

import com.meterflow.invoicing.api.BillingRunItemStatus;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemJpaRepository;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.infrastructure.item.ItemReader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

/**
 * Bounded keyset-paginated Spring Batch {@link ItemReader} reading pending {@code billing_run_items}
 * for a disjoint partition without buffering entire datasets into memory.
 */
@Component
@StepScope
public class BillingPartitionItemReader implements ItemReader<UUID> {

    private final UUID billingRunId;
    private final int partitionId;
    private final int pageSize;
    private final BillingRunItemJpaRepository itemRepository;

    private final Deque<UUID> buffer = new ArrayDeque<>();
    private UUID lastFetchedId;
    private boolean exhausted = false;

    public BillingPartitionItemReader(
            @Value("#{stepExecutionContext['billingRunId']}") String billingRunIdRaw,
            @Value("#{stepExecutionContext['partitionId']}") Integer partitionId,
            BillingRunItemJpaRepository itemRepository,
            MeterFlowBillingProperties properties
    ) {
        this.billingRunId = UUID.fromString(billingRunIdRaw);
        this.partitionId = partitionId;
        this.itemRepository = itemRepository;
        this.pageSize = Math.max(1, properties.batch().chunkSize());
    }

    @Override
    public UUID read() {
        if (buffer.isEmpty() && !exhausted) {
            fetchNextPage();
        }
        return buffer.pollFirst();
    }

    private void fetchNextPage() {
        PageRequest limit = PageRequest.of(0, pageSize);
        List<UUID> ids = lastFetchedId == null
                ? itemRepository.findFirstPartitionItemIds(
                        billingRunId, partitionId, List.of(BillingRunItemStatus.PENDING), limit)
                : itemRepository.findNextPartitionItemIds(
                        billingRunId, partitionId, List.of(BillingRunItemStatus.PENDING), lastFetchedId, limit);

        if (ids.isEmpty()) {
            exhausted = true;
            return;
        }
        buffer.addAll(ids);
        lastFetchedId = ids.get(ids.size() - 1);
        if (ids.size() < pageSize) {
            exhausted = true;
        }
    }
}
