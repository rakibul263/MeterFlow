package com.meterflow.invoicing.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface InvoiceHistoryJpaRepository extends JpaRepository<InvoiceHistoryEntity, UUID> {

    Page<InvoiceHistoryEntity> findByInvoiceIdAndOrganizationIdOrderByCreatedAtDescIdDesc(
            UUID invoiceId,
            UUID organizationId,
            Pageable pageable
    );
}
