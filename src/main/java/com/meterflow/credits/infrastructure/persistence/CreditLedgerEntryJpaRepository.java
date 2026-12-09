package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.CreditLedgerTransactionType;
import com.meterflow.shared.domain.CurrencyCode;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface CreditLedgerEntryJpaRepository extends JpaRepository<CreditLedgerEntryEntity, UUID> {

    @Query("""
            select e from CreditLedgerEntryEntity e
            where e.organizationId = :orgId
              and e.customerId = :customerId
              and (:currency is null or e.currency = :currency)
              and (:txType is null or e.transactionType = :txType)
            order by e.createdAt desc, e.id desc
            """)
    Page<CreditLedgerEntryEntity> searchCustomerLedger(
            @Param("orgId") UUID organizationId,
            @Param("customerId") UUID customerId,
            @Param("currency") CurrencyCode currency,
            @Param("txType") CreditLedgerTransactionType transactionType,
            Pageable pageable
    );

    List<CreditLedgerEntryEntity> findByCreditAccountIdOrderByCreatedAtAscIdAsc(UUID creditAccountId);
}
