package com.meterflow.payments.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface InvoicePaymentStatusJpaRepository extends JpaRepository<InvoicePaymentStatusEntity, UUID> {

    Optional<InvoicePaymentStatusEntity> findByInvoiceIdAndOrganizationId(UUID invoiceId, UUID organizationId);

    @Query(value = """
            SELECT * FROM invoice_payment_statuses
            WHERE invoice_id = :invoiceId AND organization_id = :orgId
            FOR UPDATE
            """, nativeQuery = true)
    Optional<InvoicePaymentStatusEntity> findForUpdateByInvoiceIdAndOrganizationId(
            @Param("invoiceId") UUID invoiceId,
            @Param("orgId") UUID orgId
    );
}
