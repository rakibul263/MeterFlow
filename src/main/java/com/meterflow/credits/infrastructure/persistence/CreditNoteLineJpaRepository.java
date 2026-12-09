package com.meterflow.credits.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CreditNoteLineJpaRepository extends JpaRepository<CreditNoteLineEntity, UUID> {

    List<CreditNoteLineEntity> findByCreditNoteIdOrderByLineNumberAsc(UUID creditNoteId);
}
