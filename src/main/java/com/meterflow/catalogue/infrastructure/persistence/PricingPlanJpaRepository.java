package com.meterflow.catalogue.infrastructure.persistence;

import com.meterflow.catalogue.api.PricingPlanStatus;
import com.meterflow.shared.domain.CurrencyCode;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PricingPlanJpaRepository extends JpaRepository<PricingPlanEntity, UUID> {

    boolean existsByOrganizationIdAndCode(UUID organizationId, String code);

    Optional<PricingPlanEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Query("""
            select p from PricingPlanEntity p
            where p.organizationId = :orgId
              and (:currency is null or p.currency = :currency)
              and (:status is null or p.status = :status)
            order by p.createdAt desc, p.id desc
            """)
    Page<PricingPlanEntity> searchTenantPlans(
            @Param("orgId") UUID orgId,
            @Param("currency") CurrencyCode currency,
            @Param("status") PricingPlanStatus status,
            Pageable pageable
    );
}
