package com.meterflow.payments.infrastructure.persistence;

import com.meterflow.payments.api.DunningState;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DunningRecordJpaRepository extends JpaRepository<DunningRecordEntity, UUID> {

    Optional<DunningRecordEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Query(value = """
            SELECT * FROM dunning_records
            WHERE id = :id AND organization_id = :orgId
            FOR UPDATE
            """, nativeQuery = true)
    Optional<DunningRecordEntity> findForUpdateByIdAndOrganizationId(
            @Param("id") UUID id,
            @Param("orgId") UUID orgId
    );

    @Query(value = """
            SELECT * FROM dunning_records
            WHERE organization_id = :orgId
              AND invoice_id = :invoiceId
              AND state IN ('PAST_DUE', 'RETRYING', 'SUSPENDED')
            FOR UPDATE
            """, nativeQuery = true)
    Optional<DunningRecordEntity> findOpenForUpdateByInvoice(
            @Param("orgId") UUID organizationId,
            @Param("invoiceId") UUID invoiceId
    );

    Optional<DunningRecordEntity> findFirstByOrganizationIdAndInvoiceIdOrderByCreatedAtDesc(
            UUID organizationId,
            UUID invoiceId
    );

    @Query("""
            select d from DunningRecordEntity d
            where d.organizationId = :orgId
              and d.customerId = :customerId
              and d.state in (
                com.meterflow.payments.api.DunningState.PAST_DUE,
                com.meterflow.payments.api.DunningState.RETRYING,
                com.meterflow.payments.api.DunningState.SUSPENDED
              )
            order by d.createdAt asc, d.id asc
            """)
    List<DunningRecordEntity> findOpenByCustomer(
            @Param("orgId") UUID organizationId,
            @Param("customerId") UUID customerId
    );

    @Query("""
            select d from DunningRecordEntity d
            where d.organizationId = :orgId
              and (:customerId is null or d.customerId = :customerId)
              and (:invoiceId is null or d.invoiceId = :invoiceId)
              and (:state is null or d.state = :state)
            order by d.updatedAt desc, d.id desc
            """)
    Page<DunningRecordEntity> searchDunning(
            @Param("orgId") UUID organizationId,
            @Param("customerId") UUID customerId,
            @Param("invoiceId") UUID invoiceId,
            @Param("state") DunningState state,
            Pageable pageable
    );
}
