package com.meterflow.invoicing.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaxRuleJpaRepository extends JpaRepository<TaxRuleEntity, UUID> {

    Optional<TaxRuleEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    boolean existsByOrganizationIdAndCodeAndEffectiveFrom(UUID organizationId, String code, Instant effectiveFrom);

    Page<TaxRuleEntity> findByOrganizationIdOrderByPriorityOrderAscCreatedAtDesc(UUID organizationId, Pageable pageable);

    Page<TaxRuleEntity> findByOrganizationIdAndActiveOrderByPriorityOrderAscCreatedAtDesc(
            UUID organizationId,
            boolean active,
            Pageable pageable
    );

    @Query("""
            select t from TaxRuleEntity t
            where t.organizationId = :orgId
              and t.active = true
              and t.effectiveFrom <= :refTs
              and (t.effectiveTo is null or t.effectiveTo > :refTs)
            order by t.priorityOrder asc, t.code asc, t.id asc
            """)
    List<TaxRuleEntity> findActiveEffectiveAt(
            @Param("orgId") UUID orgId,
            @Param("refTs") Instant refTs
    );
}
