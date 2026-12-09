package com.meterflow.payments.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CustomerPaymentStatusHistoryJpaRepository
        extends JpaRepository<CustomerPaymentStatusHistoryEntity, UUID> {

    List<CustomerPaymentStatusHistoryEntity> findByOrganizationIdAndCustomerIdOrderByCreatedAtDescIdDesc(
            UUID organizationId,
            UUID customerId
    );

    Page<CustomerPaymentStatusHistoryEntity> findByOrganizationIdAndCustomerIdOrderByCreatedAtDescIdDesc(
            UUID organizationId,
            UUID customerId,
            Pageable pageable
    );
}
