package com.meterflow.payments.infrastructure.persistence;

import com.meterflow.payments.api.CustomerPaymentAccountStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CustomerPaymentAccountJpaRepository extends JpaRepository<CustomerPaymentAccountEntity, UUID> {

    Optional<CustomerPaymentAccountEntity> findByOrganizationIdAndCustomerId(UUID organizationId, UUID customerId);

    @Query(value = """
            SELECT * FROM customer_payment_accounts
            WHERE organization_id = :orgId AND customer_id = :customerId
            FOR UPDATE
            """, nativeQuery = true)
    Optional<CustomerPaymentAccountEntity> findForUpdate(
            @Param("orgId") UUID orgId,
            @Param("customerId") UUID customerId
    );

    long countByOrganizationIdAndPaymentStatus(UUID organizationId, CustomerPaymentAccountStatus paymentStatus);
}
