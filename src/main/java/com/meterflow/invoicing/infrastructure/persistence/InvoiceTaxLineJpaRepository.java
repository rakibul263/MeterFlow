package com.meterflow.invoicing.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface InvoiceTaxLineJpaRepository extends JpaRepository<InvoiceTaxLineEntity, UUID> {

    List<InvoiceTaxLineEntity> findByInvoiceIdOrderByCreatedAtAscIdAsc(UUID invoiceId);

    void deleteByInvoiceId(UUID invoiceId);
}
