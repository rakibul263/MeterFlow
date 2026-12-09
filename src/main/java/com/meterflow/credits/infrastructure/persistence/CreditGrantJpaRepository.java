package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.CreditGrantStatus;
import com.meterflow.shared.domain.CurrencyCode;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CreditGrantJpaRepository extends JpaRepository<CreditGrantEntity, UUID> {

    Optional<CreditGrantEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from CreditGrantEntity g where g.id = :id and g.organizationId = :orgId")
    Optional<CreditGrantEntity> findByIdAndOrganizationIdForUpdate(
            @Param("id") UUID id,
            @Param("orgId") UUID organizationId
    );

    @Query("""
            select g from CreditGrantEntity g
            where g.organizationId = :orgId
              and g.customerId = :customerId
              and (:currency is null or g.currency = :currency)
              and (:status is null or g.status = :status)
            order by g.createdAt desc, g.id desc
            """)
    Page<CreditGrantEntity> searchCustomerGrants(
            @Param("orgId") UUID organizationId,
            @Param("customerId") UUID customerId,
            @Param("currency") CurrencyCode currency,
            @Param("status") CreditGrantStatus status,
            Pageable pageable
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select g from CreditGrantEntity g
            where g.creditAccountId = :accountId
              and g.status = com.meterflow.credits.api.CreditGrantStatus.ACTIVE
              and g.remainingAmount > 0
            order by case when g.expiresAt is null then 1 else 0 end asc,
                     g.expiresAt asc,
                     g.createdAt asc,
                     g.id asc
            """)
    List<CreditGrantEntity> findActiveGrantsForFefoUpdate(@Param("accountId") UUID accountId);

    @Query(value = """
            SELECT id
            FROM credit_grants
            WHERE expires_at IS NOT NULL
              AND expires_at <= :now
              AND remaining_amount > 0
              AND status = 'ACTIVE'
            ORDER BY expires_at ASC, id ASC
            LIMIT :batchSize
            """, nativeQuery = true)
    List<UUID> findDueExpirableGrantIds(
            @Param("now") Instant now,
            @Param("batchSize") int batchSize
    );
}
