package com.meterflow.identity.infrastructure;

import com.meterflow.identity.domain.RefreshToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenJpaRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select rt from RefreshToken rt where rt.tokenHash = :tokenHash")
    Optional<RefreshToken> findForUpdateByTokenHash(@Param("tokenHash") String tokenHash);

    @Modifying
    @Query("update RefreshToken rt set rt.revokedAt = :now, rt.revokedReason = :reason " +
           "where rt.familyId = :familyId and rt.revokedAt is null")
    int revokeActiveFamily(
            @Param("familyId") UUID familyId,
            @Param("reason") String reason,
            @Param("now") Instant now
    );

    @Modifying
    @Query("update RefreshToken rt set rt.revokedAt = :now, rt.revokedReason = :reason " +
           "where rt.userId = :userId and rt.revokedAt is null")
    int revokeAllActiveByUserId(
            @Param("userId") UUID userId,
            @Param("reason") String reason,
            @Param("now") Instant now
    );
}
