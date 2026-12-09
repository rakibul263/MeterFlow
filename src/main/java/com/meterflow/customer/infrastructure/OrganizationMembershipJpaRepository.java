package com.meterflow.customer.infrastructure;

import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.customer.domain.MembershipStatus;
import com.meterflow.customer.domain.OrganizationMembership;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrganizationMembershipJpaRepository extends JpaRepository<OrganizationMembership, UUID> {

    Optional<OrganizationMembership> findByOrganizationIdAndUserId(UUID organizationId, UUID userId);

    Optional<OrganizationMembership> findByIdAndOrganizationId(UUID id, UUID organizationId);

    Page<OrganizationMembership> findByOrganizationIdAndStatus(
            UUID organizationId,
            MembershipStatus status,
            Pageable pageable
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select m from OrganizationMembership m
            where m.organizationId = :organizationId
              and m.role = :role
              and m.status = :status
            """)
    List<OrganizationMembership> findByOrganizationIdAndRoleAndStatusForUpdate(
            @Param("organizationId") UUID organizationId,
            @Param("role") OrganizationRole role,
            @Param("status") MembershipStatus status
    );
}
