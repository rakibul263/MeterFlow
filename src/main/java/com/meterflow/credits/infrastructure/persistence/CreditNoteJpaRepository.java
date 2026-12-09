package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.CreditNoteStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CreditNoteJpaRepository extends JpaRepository<CreditNoteEntity, UUID> {

    Optional<CreditNoteEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select cn from CreditNoteEntity cn where cn.id = :id and cn.organizationId = :orgId")
    Optional<CreditNoteEntity> findByIdAndOrganizationIdForUpdate(
            @Param("id") UUID id,
            @Param("orgId") UUID organizationId
    );

    @Query("""
            select cn from CreditNoteEntity cn
            where cn.organizationId = :orgId
              and (:customerId is null or cn.customerId = :customerId)
              and (:invoiceId is null or cn.invoiceId = :invoiceId)
              and (:status is null or cn.status = :status)
            order by cn.createdAt desc, cn.id desc
            """)
    Page<CreditNoteEntity> searchCreditNotes(
            @Param("orgId") UUID organizationId,
            @Param("customerId") UUID customerId,
            @Param("invoiceId") UUID invoiceId,
            @Param("status") CreditNoteStatus status,
            Pageable pageable
    );

    List<CreditNoteEntity> findByOrganizationIdAndInvoiceIdOrderByCreatedAtDescIdDesc(
            UUID organizationId,
            UUID invoiceId
    );

    @Query("""
            select coalesce(sum(cn.subtotalAmount), 0) from CreditNoteEntity cn
            where cn.invoiceId = :invoiceId
              and cn.status in (
                  com.meterflow.credits.api.CreditNoteStatus.DRAFT,
                  com.meterflow.credits.api.CreditNoteStatus.PENDING_APPROVAL,
                  com.meterflow.credits.api.CreditNoteStatus.APPROVED
              )
            """)
    BigDecimal sumUnfinalizedReservedSubtotalByInvoice(@Param("invoiceId") UUID invoiceId);

    @Query("""
            select coalesce(sum(cn.taxAmount), 0) from CreditNoteEntity cn
            where cn.invoiceId = :invoiceId
              and cn.status in (
                  com.meterflow.credits.api.CreditNoteStatus.DRAFT,
                  com.meterflow.credits.api.CreditNoteStatus.PENDING_APPROVAL,
                  com.meterflow.credits.api.CreditNoteStatus.APPROVED
              )
            """)
    BigDecimal sumUnfinalizedReservedTaxByInvoice(@Param("invoiceId") UUID invoiceId);

    @Query("""
            select coalesce(sum(cn.totalAmount), 0) from CreditNoteEntity cn
            where cn.invoiceId = :invoiceId
              and cn.status in (
                  com.meterflow.credits.api.CreditNoteStatus.DRAFT,
                  com.meterflow.credits.api.CreditNoteStatus.PENDING_APPROVAL,
                  com.meterflow.credits.api.CreditNoteStatus.APPROVED
              )
            """)
    BigDecimal sumUnfinalizedReservedTotalByInvoice(@Param("invoiceId") UUID invoiceId);
}
