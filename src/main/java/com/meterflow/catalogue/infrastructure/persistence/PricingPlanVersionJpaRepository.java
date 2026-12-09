package com.meterflow.catalogue.infrastructure.persistence;

import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PricingPlanVersionJpaRepository extends JpaRepository<PricingPlanVersionEntity, UUID> {

    Optional<PricingPlanVersionEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    Optional<PricingPlanVersionEntity> findByIdAndPricingPlanIdAndOrganizationId(
            UUID id,
            UUID pricingPlanId,
            UUID organizationId
    );

    @Query("select coalesce(max(v.versionNumber), 0) from PricingPlanVersionEntity v where v.pricingPlanId = :planId")
    int findMaxVersionNumberByPricingPlanId(@Param("planId") UUID planId);

    @Query("""
            select v from PricingPlanVersionEntity v
            where v.organizationId = :orgId
              and v.pricingPlanId = :planId
              and (:status is null or v.status = :status)
            order by v.versionNumber desc
            """)
    Page<PricingPlanVersionEntity> searchPlanVersions(
            @Param("orgId") UUID orgId,
            @Param("planId") UUID planId,
            @Param("status") PricingPlanVersionStatus status,
            Pageable pageable
    );
}
