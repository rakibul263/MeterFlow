package com.meterflow.payments.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentAttemptJpaRepository extends JpaRepository<PaymentAttemptEntity, UUID> {

    List<PaymentAttemptEntity> findByPaymentIdOrderByAttemptNumberAsc(UUID paymentId);

    List<PaymentAttemptEntity> findByOrganizationIdAndInvoiceIdOrderByInitiatedAtAscIdAsc(
            UUID organizationId,
            UUID invoiceId
    );

    Optional<PaymentAttemptEntity> findByPaymentIdAndAttemptNumber(UUID paymentId, int attemptNumber);
}
