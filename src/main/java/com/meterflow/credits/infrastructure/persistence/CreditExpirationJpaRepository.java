package com.meterflow.credits.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface CreditExpirationJpaRepository extends JpaRepository<CreditExpirationEntity, UUID> {

    boolean existsByCreditGrantId(UUID creditGrantId);
}
