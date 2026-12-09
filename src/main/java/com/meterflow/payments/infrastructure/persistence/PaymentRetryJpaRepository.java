package com.meterflow.payments.infrastructure.persistence;

import com.meterflow.payments.api.PaymentRetryStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRetryJpaRepository extends JpaRepository<PaymentRetryEntity, UUID> {

    List<PaymentRetryEntity> findByDunningRecordIdOrderByRetryDayOffsetAsc(UUID dunningRecordId);

    List<PaymentRetryEntity> findByDunningRecordIdAndStatusOrderByRetryDayOffsetAsc(
            UUID dunningRecordId,
            PaymentRetryStatus status
    );

    @Query(value = """
            SELECT id FROM payment_retries
            WHERE status = 'SCHEDULED'
              AND scheduled_at <= :now
            ORDER BY scheduled_at ASC, retry_day_offset ASC, id ASC
            LIMIT :batchSize
            """, nativeQuery = true)
    List<UUID> findDueScheduledRetryIds(
            @Param("now") Instant now,
            @Param("batchSize") int batchSize
    );

    @Query(value = """
            SELECT id FROM payment_retries
            WHERE organization_id = :orgId
              AND status = 'SCHEDULED'
              AND scheduled_at <= :now
            ORDER BY scheduled_at ASC, retry_day_offset ASC, id ASC
            LIMIT :batchSize
            """, nativeQuery = true)
    List<UUID> findDueScheduledRetryIdsForOrganization(
            @Param("orgId") UUID organizationId,
            @Param("now") Instant now,
            @Param("batchSize") int batchSize
    );

    @Query(value = """
            SELECT * FROM payment_retries
            WHERE id = :id
              AND status = 'SCHEDULED'
              AND scheduled_at <= :now
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<PaymentRetryEntity> claimDueRetryById(
            @Param("id") UUID id,
            @Param("now") Instant now
    );

    @Query(value = """
            SELECT * FROM payment_retries
            WHERE id = :id AND organization_id = :orgId
            FOR UPDATE
            """, nativeQuery = true)
    Optional<PaymentRetryEntity> findForUpdateByIdAndOrganizationId(
            @Param("id") UUID id,
            @Param("orgId") UUID orgId
    );
}
