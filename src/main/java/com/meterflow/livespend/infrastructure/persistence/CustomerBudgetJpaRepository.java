package com.meterflow.livespend.infrastructure.persistence;

import com.meterflow.livespend.api.BudgetScope;
import com.meterflow.livespend.api.BudgetStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CustomerBudgetJpaRepository extends JpaRepository<CustomerBudgetEntity, UUID> {

    Optional<CustomerBudgetEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    Optional<CustomerBudgetEntity> findByOrganizationIdAndIdempotencyKey(UUID organizationId, String idempotencyKey);

    List<CustomerBudgetEntity> findByOrganizationIdAndCustomerIdAndActiveTrueOrderByCreatedAtAscIdAsc(
            UUID organizationId,
            UUID customerId
    );

    @Query("""
            select b from CustomerBudgetEntity b
            where b.organizationId = :orgId
              and (:customerId is null or b.customerId = :customerId)
              and (:subscriptionId is null or b.subscriptionId = :subscriptionId)
              and (:metricId is null or b.metricId = :metricId)
              and (:scope is null or b.scope = :scope)
              and (:status is null or b.status = :status)
            order by b.createdAt desc, b.id desc
            """)
    Page<CustomerBudgetEntity> searchBudgets(
            @Param("orgId") UUID orgId,
            @Param("customerId") UUID customerId,
            @Param("subscriptionId") UUID subscriptionId,
            @Param("metricId") UUID metricId,
            @Param("scope") BudgetScope scope,
            @Param("status") BudgetStatus status,
            Pageable pageable
    );
}
