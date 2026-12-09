package com.meterflow.livespend.infrastructure.persistence;

import com.meterflow.livespend.api.AlertDeliveryStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface BudgetThresholdAlertJpaRepository extends JpaRepository<BudgetThresholdAlertEntity, UUID> {

    List<BudgetThresholdAlertEntity> findByBudgetIdAndBillingPeriodKeyOrderByThresholdPercentAsc(
            UUID budgetId,
            String billingPeriodKey
    );

    Page<BudgetThresholdAlertEntity> findByOrganizationIdAndBudgetIdOrderByTriggeredAtDescThresholdPercentDesc(
            UUID organizationId,
            UUID budgetId,
            Pageable pageable
    );

    @Query("""
            select a from BudgetThresholdAlertEntity a
            where a.organizationId = :orgId
              and (:customerId is null or a.customerId = :customerId)
              and (:budgetId is null or a.budgetId = :budgetId)
              and (:status is null or a.deliveryStatus = :status)
            order by a.triggeredAt desc, a.thresholdPercent desc
            """)
    Page<BudgetThresholdAlertEntity> searchAlerts(
            @Param("orgId") UUID orgId,
            @Param("customerId") UUID customerId,
            @Param("budgetId") UUID budgetId,
            @Param("status") AlertDeliveryStatus status,
            Pageable pageable
    );
}
