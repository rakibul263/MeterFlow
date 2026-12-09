package com.meterflow.invoicing.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface InvoiceLineJpaRepository extends JpaRepository<InvoiceLineEntity, UUID> {

    List<InvoiceLineEntity> findByInvoiceIdOrderByLineNumberAsc(UUID invoiceId);

    void deleteByInvoiceId(UUID invoiceId);
}
