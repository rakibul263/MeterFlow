package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.CreditReversalTargetType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface CreditReversalJpaRepository extends JpaRepository<CreditReversalEntity, UUID> {

    @Query("""
            select coalesce(sum(r.reversalAmount), 0) from CreditReversalEntity r
            where r.organizationId = :orgId
              and r.targetType = :targetType
              and r.targetId = :targetId
            """)
    BigDecimal sumReversedAmountForTarget(
            @Param("orgId") UUID organizationId,
            @Param("targetType") CreditReversalTargetType targetType,
            @Param("targetId") UUID targetId
    );

    List<CreditReversalEntity> findByOrganizationIdAndTargetTypeAndTargetIdOrderByCreatedAtDescIdDesc(
            UUID organizationId,
            CreditReversalTargetType targetType,
            UUID targetId
    );
}
