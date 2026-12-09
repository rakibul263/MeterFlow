package com.meterflow.invoicing.application;

import com.meterflow.invoicing.api.BillingRunItemStatus;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemJpaRepository;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.partition.Partitioner;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Spring Batch {@link Partitioner} creating execution contexts solely for active
 * partition buckets containing pending work items.
 */
@Component
@StepScope
public class BillingPartitioner implements Partitioner {

    private final UUID billingRunId;
    private final BillingRunItemJpaRepository itemRepository;

    public BillingPartitioner(
            @Value("#{jobParameters['billingRunId']}") String billingRunIdRaw,
            BillingRunItemJpaRepository itemRepository
    ) {
        this.billingRunId = UUID.fromString(billingRunIdRaw);
        this.itemRepository = itemRepository;
    }

    @Override
    public Map<String, ExecutionContext> partition(int gridSize) {
        List<Integer> activePartitions = itemRepository.findActivePartitionIds(
                billingRunId, List.of(BillingRunItemStatus.PENDING));

        Map<String, ExecutionContext> result = new LinkedHashMap<>();
        for (Integer partitionId : activePartitions) {
            ExecutionContext ctx = new ExecutionContext();
            ctx.putString("billingRunId", billingRunId.toString());
            ctx.putInt("partitionId", partitionId);
            result.put("partition" + partitionId, ctx);
        }
        return result;
    }
}
