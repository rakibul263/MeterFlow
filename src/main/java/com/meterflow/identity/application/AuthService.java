package com.meterflow.identity.application;

import com.meterflow.identity.api.AuthTokenPair;
import com.meterflow.identity.api.LoginRequest;
import com.meterflow.identity.api.LoginResponse;
import com.meterflow.identity.api.UiAuthenticationApi;
import com.meterflow.identity.api.UserSummary;
import com.meterflow.identity.domain.EmailNormalizer;
import com.meterflow.identity.domain.IdentityErrorCode;
import com.meterflow.identity.domain.IdentityException;
import com.meterflow.identity.domain.RefreshToken;
import com.meterflow.identity.domain.TokenHasher;
import com.meterflow.identity.domain.UserAccount;
import com.meterflow.identity.infrastructure.RefreshTokenJpaRepository;
import com.meterflow.identity.infrastructure.UserAccountJpaRepository;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.UuidV7Generator;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * Handles credential login, atomic refresh-token rotation with reuse detection, and logout revocation.
 */
@Service
public class AuthService implements UiAuthenticationApi {

    private final UserAccountJpaRepository userRepository;
    private final RefreshTokenJpaRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService jwtTokenService;
    private final MeterFlowJwtProperties jwtProperties;
    private final UserAccountService userAccountService;
    private final TokenFamilyRevocationService familyRevocationService;
    private final AuthRateLimiter authRateLimiter;
    private final AuditRecorder auditRecorder;
    private final ClockProvider clockProvider;
    private final String dummyPasswordHash;

    public AuthService(
            UserAccountJpaRepository userRepository,
            RefreshTokenJpaRepository refreshTokenRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenService jwtTokenService,
            MeterFlowJwtProperties jwtProperties,
            UserAccountService userAccountService,
            TokenFamilyRevocationService familyRevocationService,
            AuthRateLimiter authRateLimiter,
            AuditRecorder auditRecorder,
            ClockProvider clockProvider
    ) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenService = jwtTokenService;
        this.jwtProperties = jwtProperties;
        this.userAccountService = userAccountService;
        this.familyRevocationService = familyRevocationService;
        this.authRateLimiter = authRateLimiter;
        this.auditRecorder = auditRecorder;
        this.clockProvider = clockProvider;
        this.dummyPasswordHash = passwordEncoder.encode("meterflow-dummy-timing-guard");
    }

    @Transactional
    public LoginResponse login(LoginRequest request, String clientIp) {
        authRateLimiter.checkAllowed("login", clientIp);

        String normalizedEmail = EmailNormalizer.normalize(request.email());
        Optional<UserAccount> candidate = userRepository.findByEmail(normalizedEmail);

        if (candidate.isEmpty()) {
            passwordEncoder.matches(request.password(), dummyPasswordHash);
            recordFailedLogin(null, "USER_NOT_FOUND", clientIp);
            throw invalidCredentials();
        }

        UserAccount user = candidate.get();
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            recordFailedLogin(user.getId(), "BAD_PASSWORD", clientIp);
            throw invalidCredentials();
        }
        if (!user.isActive()) {
            recordFailedLogin(user.getId(), "ACCOUNT_" + user.getStatus().name(), clientIp);
            throw invalidCredentials();
        }

        Instant now = clockProvider.now();
        user.recordLogin(now);

        AuthTokenPair tokens = userAccountService.issueTokensForUser(user.getId());
        UserSummary summary = userAccountService.toSummary(user);

        auditRecorder.record(new AuditEventCommand(
                user.getId(),
                user.getPlatformRole().name(),
                null,
                "USER_LOGIN_SUCCESS",
                "UserAccount",
                user.getId(),
                Map.of(),
                clientIp
        ));

        return new LoginResponse(summary, tokens);
    }

    @Transactional
    public LoginResponse refresh(String rawRefreshToken, String clientIp) {
        authRateLimiter.checkAllowed("refresh", clientIp);

        String tokenHash = TokenHasher.sha256Hex(rawRefreshToken);
        RefreshToken existing = refreshTokenRepository.findForUpdateByTokenHash(tokenHash)
                .orElseThrow(() -> new IdentityException(
                        IdentityErrorCode.INVALID_REFRESH_TOKEN,
                        "Refresh token is invalid or expired."
                ));

        Instant now = clockProvider.now();

        if (existing.isRevoked()) {
            familyRevocationService.revokeFamilyOnReuse(existing.getUserId(), existing.getFamilyId(), clientIp);
            throw new IdentityException(
                    IdentityErrorCode.TOKEN_REUSE_DETECTED,
                    "Refresh token reuse detected. Session family has been revoked."
            );
        }

        if (existing.isExpiredAt(now)) {
            existing.revoke("EXPIRED", now);
            throw new IdentityException(
                    IdentityErrorCode.INVALID_REFRESH_TOKEN,
                    "Refresh token is invalid or expired."
            );
        }

        UserAccount user = userRepository.findById(existing.getUserId())
                .filter(UserAccount::isActive)
                .orElseThrow(this::invalidCredentials);

        String newRawRefreshToken = TokenHasher.generateOpaqueRefreshToken();
        String newTokenHash = TokenHasher.sha256Hex(newRawRefreshToken);
        RefreshToken replacement = new RefreshToken(
                UuidV7Generator.next(),
                user.getId(),
                existing.getFamilyId(),
                newTokenHash,
                now.plus(jwtProperties.refreshTokenTtl()),
                now
        );

        existing.revokeAsRotated(replacement.getId(), now);
        refreshTokenRepository.save(replacement);

        String accessToken = jwtTokenService.issueAccessToken(user);
        AuthTokenPair tokens = new AuthTokenPair(
                accessToken,
                newRawRefreshToken,
                "Bearer",
                jwtTokenService.accessTokenTtlSeconds()
        );

        return new LoginResponse(userAccountService.toSummary(user), tokens);
    }

    @Transactional
    public void logout(String rawRefreshToken, String clientIp) {
        String tokenHash = TokenHasher.sha256Hex(rawRefreshToken);
        refreshTokenRepository.findForUpdateByTokenHash(tokenHash).ifPresent(token -> {
            Instant now = clockProvider.now();
            if (!token.isRevoked()) {
                token.revoke("LOGOUT", now);
                auditRecorder.record(new AuditEventCommand(
                        token.getUserId(),
                        "USER",
                        null,
                        "USER_LOGOUT",
                        "RefreshToken",
                        token.getId(),
                        Map.of("familyId", token.getFamilyId().toString()),
                        clientIp
                ));
            }
        });
    }

    private IdentityException invalidCredentials() {
        return new IdentityException(
                IdentityErrorCode.INVALID_CREDENTIALS,
                "Invalid email or password."
        );
    }

    private void recordFailedLogin(java.util.UUID userId, String reason, String clientIp) {
        auditRecorder.recordIndependent(new AuditEventCommand(
                userId,
                "ANONYMOUS",
                null,
                "USER_LOGIN_FAILED",
                "UserAccount",
                userId != null ? userId : new java.util.UUID(0L, 0L),
                Map.of("reason", reason),
                clientIp
        ));
    }
}
