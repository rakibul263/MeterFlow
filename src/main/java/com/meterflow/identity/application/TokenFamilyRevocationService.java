package com.meterflow.identity.application;

import com.meterflow.identity.infrastructure.RefreshTokenJpaRepository;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/**
 * Isolates refresh-token family revocation in an independent transaction so security revocations
 * commit even when the outer refresh call throws HTTP 401.
 */
@Service
public class TokenFamilyRevocationService {

    private final RefreshTokenJpaRepository refreshTokenRepository;
    private final AuditRecorder auditRecorder;
    private final ClockProvider clockProvider;

    public TokenFamilyRevocationService(
            RefreshTokenJpaRepository refreshTokenRepository,
            AuditRecorder auditRecorder,
            ClockProvider clockProvider
    ) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.auditRecorder = auditRecorder;
        this.clockProvider = clockProvider;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void revokeFamilyOnReuse(UUID userId, UUID familyId, String ipAddress) {
        refreshTokenRepository.revokeActiveFamily(familyId, "REUSE_DETECTED", clockProvider.now());
        auditRecorder.record(new AuditEventCommand(
                userId,
                "USER",
                null,
                "REFRESH_TOKEN_REUSE_REVOKED",
                "RefreshTokenFamily",
                familyId,
                Map.of("reason", "REUSE_DETECTED"),
                ipAddress
        ));
    }
}
