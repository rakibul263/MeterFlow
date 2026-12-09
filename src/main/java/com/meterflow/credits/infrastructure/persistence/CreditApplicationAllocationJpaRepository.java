package com.meterflow.credits.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface CreditApplicationAllocationJpaRepository extends JpaRepository<CreditApplicationAllocationEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from CreditApplicationAllocationEntity a where a.creditApplicationId = :appId order by a.createdAt asc, a.id asc")
    List<CreditApplicationAllocationEntity> findByCreditApplicationIdForUpdate(@Param("appId") UUID applicationId);
}
