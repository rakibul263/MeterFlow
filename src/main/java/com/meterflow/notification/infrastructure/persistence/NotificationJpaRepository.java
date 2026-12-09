package com.meterflow.notification.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface NotificationJpaRepository extends JpaRepository<NotificationEntity, UUID> {

    Optional<NotificationEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Query("""
            select n from NotificationEntity n
            where n.organizationId = :orgId
              and (:customerId is null or n.customerId = :customerId)
              and (:status is null or n.status = :status)
            order by n.createdAt desc, n.id desc
            """)
    Page<NotificationEntity> searchNotifications(
            @Param("orgId") UUID orgId,
            @Param("customerId") UUID customerId,
            @Param("status") String status,
            Pageable pageable
    );

    @Query("""
            select count(n) from NotificationEntity n
            where n.organizationId = :orgId
              and (:customerId is null or n.customerId = :customerId)
              and n.status = 'UNREAD'
            """)
    long countUnread(
            @Param("orgId") UUID orgId,
            @Param("customerId") UUID customerId
    );
}
