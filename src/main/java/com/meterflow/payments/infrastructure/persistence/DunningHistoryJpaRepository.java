package com.meterflow.payments.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface DunningHistoryJpaRepository extends JpaRepository<DunningHistoryEntity, UUID> {

    List<DunningHistoryEntity> findByDunningRecordIdOrderByCreatedAtDescIdDesc(UUID dunningRecordId);
}
