package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.shared.domain.CurrencyCode;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CreditAccountJpaRepository extends JpaRepository<CreditAccountEntity, UUID> {

    List<CreditAccountEntity> findByOrganizationIdAndCustomerIdOrderByCurrencyAsc(
            UUID organizationId,
            UUID customerId
    );

    Optional<CreditAccountEntity> findByOrganizationIdAndCustomerIdAndCurrency(
            UUID organizationId,
            UUID customerId,
            CurrencyCode currency
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from CreditAccountEntity a where a.organizationId = :orgId and a.customerId = :customerId and a.currency = :currency")
    Optional<CreditAccountEntity> findByOrgAndCustomerAndCurrencyForUpdate(
            @Param("orgId") UUID organizationId,
            @Param("customerId") UUID customerId,
            @Param("currency") CurrencyCode currency
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from CreditAccountEntity a where a.id = :id and a.organizationId = :orgId")
    Optional<CreditAccountEntity> findByIdAndOrganizationIdForUpdate(
            @Param("id") UUID id,
            @Param("orgId") UUID organizationId
    );
}
