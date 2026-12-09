package com.meterflow.invoicing.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface InvoiceProrationConsumptionJpaRepository
        extends JpaRepository<InvoiceProrationConsumptionEntity, UUID> {

    boolean existsByProrationAdjustmentId(UUID prorationAdjustmentId);

    @Query("select c.prorationAdjustmentId from InvoiceProrationConsumptionEntity c where c.subscriptionId = :subId")
    List<UUID> findConsumedIdsBySubscription(@Param("subId") UUID subId);

    void deleteByInvoiceId(UUID invoiceId);
}
