package com.meterflow.metering.infrastructure;

import com.meterflow.metering.domain.UsageEventBatch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface UsageEventBatchJpaRepository extends JpaRepository<UsageEventBatch, UUID> {
}

