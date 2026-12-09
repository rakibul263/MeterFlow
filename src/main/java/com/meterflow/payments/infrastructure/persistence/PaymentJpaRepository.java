package com.meterflow.payments.infrastructure.persistence;

import com.meterflow.payments.api.PaymentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentJpaRepository extends JpaRepository<PaymentEntity, UUID> {

    Optional<PaymentEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Query(value = """
            SELECT * FROM payments
            WHERE id = :id AND organization_id = :orgId
            FOR UPDATE
            """, nativeQuery = true)
    Optional<PaymentEntity> findForUpdateByIdAndOrganizationId(
            @Param("id") UUID id,
            @Param("orgId") UUID orgId
    );

    Optional<PaymentEntity> findByOrganizationIdAndIdempotencyKey(UUID organizationId, String idempotencyKey);

    List<PaymentEntity> findByOrganizationIdAndInvoiceIdOrderByCreatedAtDescIdDesc(UUID organizationId, UUID invoiceId);

    Optional<PaymentEntity> findFirstByOrganizationIdAndInvoiceIdAndStatusInOrderByCreatedAtDesc(
            UUID organizationId,
            UUID invoiceId,
            Collection<PaymentStatus> statuses
    );

    @Query("""
            select coalesce(sum(p.amount), 0)
            from PaymentEntity p
            where p.organizationId = :orgId
              and p.invoiceId = :invoiceId
              and p.status = com.meterflow.payments.api.PaymentStatus.SUCCEEDED
            """)
    BigDecimal sumSettledAmountForInvoice(
            @Param("orgId") UUID organizationId,
            @Param("invoiceId") UUID invoiceId
    );

    @Query("""
            select p from PaymentEntity p
            where p.organizationId = :orgId
              and (:customerId is null or p.customerId = :customerId)
              and (:invoiceId is null or p.invoiceId = :invoiceId)
              and (:status is null or p.status = :status)
            order by p.createdAt desc, p.id desc
            """)
    Page<PaymentEntity> searchPayments(
            @Param("orgId") UUID organizationId,
            @Param("customerId") UUID customerId,
            @Param("invoiceId") UUID invoiceId,
            @Param("status") PaymentStatus status,
            Pageable pageable
    );
}
