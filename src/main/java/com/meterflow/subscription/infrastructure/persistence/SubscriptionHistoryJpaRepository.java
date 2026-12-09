package com.meterflow.subscription.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface SubscriptionHistoryJpaRepository extends JpaRepository<SubscriptionHistoryEntity, UUID> {

    Page<SubscriptionHistoryEntity> findBySubscriptionIdAndOrganizationIdOrderByCreatedAtDesc(
            UUID subscriptionId,
            UUID organizationId,
            Pageable pageable
    );
}
