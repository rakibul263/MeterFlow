package com.meterflow.customer.infrastructure;

import com.meterflow.customer.domain.Organization;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface OrganizationJpaRepository extends JpaRepository<Organization, UUID> {

    boolean existsBySlug(String slug);

    Optional<Organization> findBySlug(String slug);

    @Query("""
            select o.id from Organization o
            join OrganizationMembership m on m.organizationId = o.id
            where m.userId = :userId
              and m.status = com.meterflow.customer.domain.MembershipStatus.ACTIVE
              and o.status = com.meterflow.customer.domain.OrganizationStatus.ACTIVE
            order by o.createdAt asc
            """)
    java.util.List<UUID> findActiveOrganizationIdsByUserId(@Param("userId") UUID userId);

    @Query("""
            select o from Organization o
            join OrganizationMembership m on m.organizationId = o.id
            where m.userId = :userId
              and m.status = com.meterflow.customer.domain.MembershipStatus.ACTIVE
              and o.status <> com.meterflow.customer.domain.OrganizationStatus.DEACTIVATED
            """)
    Page<Organization> findAccessibleByUserId(@Param("userId") UUID userId, Pageable pageable);
}
