package com.meterflow.catalogue.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PricingCalculationJpaRepository extends JpaRepository<PricingCalculationEntity, UUID> {

    Optional<PricingCalculationEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Query("""
            select c from PricingCalculationEntity c
            where c.organizationId = :orgId
              and (:customerId is null or c.customerId = :customerId)
              and (:planVersionId is null or c.pricingPlanVersionId = :planVersionId)
            order by c.calculatedAt desc, c.id desc
            """)
    Page<PricingCalculationEntity> searchCalculations(
            @Param("orgId") UUID orgId,
            @Param("customerId") UUID customerId,
            @Param("planVersionId") UUID planVersionId,
            Pageable pageable
    );
}
