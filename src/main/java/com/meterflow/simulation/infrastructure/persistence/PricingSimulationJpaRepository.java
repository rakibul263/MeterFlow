package com.meterflow.simulation.infrastructure.persistence;

import com.meterflow.simulation.api.SimulationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PricingSimulationJpaRepository extends JpaRepository<PricingSimulationEntity, UUID> {

    Optional<PricingSimulationEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Query("""
            select s from PricingSimulationEntity s
            where s.organizationId = :orgId
              and (:customerId is null or s.customerId = :customerId)
              and (:originalInvoiceId is null or s.originalInvoiceId = :originalInvoiceId)
              and (:alternativePlanVersionId is null or s.alternativePlanVersionId = :alternativePlanVersionId)
              and (:status is null or s.status = :status)
            order by s.createdAt desc, s.id desc
            """)
    Page<PricingSimulationEntity> searchSimulations(
            @Param("orgId") UUID organizationId,
            @Param("customerId") UUID customerId,
            @Param("originalInvoiceId") UUID originalInvoiceId,
            @Param("alternativePlanVersionId") UUID alternativePlanVersionId,
            @Param("status") SimulationStatus status,
            Pageable pageable
    );
}
