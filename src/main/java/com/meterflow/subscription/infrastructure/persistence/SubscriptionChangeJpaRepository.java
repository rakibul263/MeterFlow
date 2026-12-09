package com.meterflow.subscription.infrastructure.persistence;

import com.meterflow.subscription.api.SubscriptionChangeStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionChangeJpaRepository extends JpaRepository<SubscriptionChangeEntity, UUID> {

    Optional<SubscriptionChangeEntity> findByIdAndSubscriptionIdAndOrganizationId(
            UUID id,
            UUID subscriptionId,
            UUID organizationId
    );

    List<SubscriptionChangeEntity> findBySubscriptionIdAndStatusOrderByCreatedAtAsc(
            UUID subscriptionId,
            SubscriptionChangeStatus status
    );

    Page<SubscriptionChangeEntity> findBySubscriptionIdAndOrganizationIdOrderByCreatedAtDesc(
            UUID subscriptionId,
            UUID organizationId,
            Pageable pageable
    );
}
