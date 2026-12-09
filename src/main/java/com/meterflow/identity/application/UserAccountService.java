package com.meterflow.identity.application;

import com.meterflow.identity.api.AuthTokenPair;
import com.meterflow.identity.api.ChangePasswordRequest;
import com.meterflow.identity.api.RegisterUserCommand;
import com.meterflow.identity.api.UpdateProfileRequest;
import com.meterflow.identity.api.UserIdentityApi;
import com.meterflow.identity.api.UserProfileResponse;
import com.meterflow.identity.api.UserSummary;
import com.meterflow.identity.domain.EmailNormalizer;
import com.meterflow.identity.domain.IdentityErrorCode;
import com.meterflow.identity.domain.IdentityException;
import com.meterflow.identity.domain.PasswordPolicyValidator;
import com.meterflow.identity.domain.RefreshToken;
import com.meterflow.identity.domain.TokenHasher;
import com.meterflow.identity.domain.UserAccount;
import com.meterflow.identity.infrastructure.RefreshTokenJpaRepository;
import com.meterflow.identity.infrastructure.UserAccountJpaRepository;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.api.UuidV7Generator;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Manages user identity registration, safe profile updates, password changes, and token issuance.
 */
@Service
public class UserAccountService implements UserIdentityApi {

    private final UserAccountJpaRepository userRepository;
    private final RefreshTokenJpaRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService jwtTokenService;
    private final MeterFlowJwtProperties jwtProperties;
    private final AuthRateLimiter authRateLimiter;
    private final AuditRecorder auditRecorder;
    private final ClockProvider clockProvider;

    public UserAccountService(
            UserAccountJpaRepository userRepository,
            RefreshTokenJpaRepository refreshTokenRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenService jwtTokenService,
            MeterFlowJwtProperties jwtProperties,
            AuthRateLimiter authRateLimiter,
            AuditRecorder auditRecorder,
            ClockProvider clockProvider
    ) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenService = jwtTokenService;
        this.jwtProperties = jwtProperties;
        this.authRateLimiter = authRateLimiter;
        this.auditRecorder = auditRecorder;
        this.clockProvider = clockProvider;
    }

    @Override
    public void checkRegistrationRateLimit(String clientIp) {
        authRateLimiter.checkAllowed("register", clientIp);
    }

    @Override
    @Transactional
    public UserSummary registerUser(RegisterUserCommand command) {
        String normalizedEmail = EmailNormalizer.normalize(command.email());
        PasswordPolicyValidator.validate(command.rawPassword(), normalizedEmail);

        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new IdentityException(
                    IdentityErrorCode.EMAIL_ALREADY_REGISTERED,
                    "An account with this email already exists."
            );
        }

        Instant now = clockProvider.now();
        String firstName = command.firstName().trim();
        String lastName = command.lastName().trim();
        String displayName = firstName + " " + lastName;
        String passwordHash = passwordEncoder.encode(command.rawPassword());

        UserAccount user = new UserAccount(
                UuidV7Generator.next(),
                normalizedEmail,
                passwordHash,
                firstName,
                lastName,
                displayName,
                PlatformRole.USER,
                now
        );

        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            throw new IdentityException(
                    IdentityErrorCode.EMAIL_ALREADY_REGISTERED,
                    "An account with this email already exists."
            );
        }

        auditRecorder.record(new AuditEventCommand(
                user.getId(),
                PlatformRole.USER.name(),
                null,
                "USER_REGISTERED",
                "UserAccount",
                user.getId(),
                Map.of("email", normalizedEmail),
                command.clientIp()
        ));

        return toSummary(user);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UserSummary> findByEmail(String rawEmail) {
        String normalized = EmailNormalizer.normalize(rawEmail);
        return userRepository.findByEmail(normalized).map(this::toSummary);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UserSummary> findById(UUID userId) {
        return userRepository.findById(userId).map(this::toSummary);
    }

    @Override
    @Transactional
    public AuthTokenPair issueTokensForUser(UUID userId) {
        UserAccount user = userRepository.findById(userId)
                .orElseThrow(() -> new IdentityException(
                        IdentityErrorCode.INVALID_CREDENTIALS,
                        "Invalid authentication credentials."
                ));
        Instant now = clockProvider.now();
        String accessToken = jwtTokenService.issueAccessToken(user);
        String rawRefreshToken = TokenHasher.generateOpaqueRefreshToken();
        String tokenHash = TokenHasher.sha256Hex(rawRefreshToken);
        UUID familyId = UuidV7Generator.next();

        RefreshToken refreshToken = new RefreshToken(
                UuidV7Generator.next(),
                user.getId(),
                familyId,
                tokenHash,
                now.plus(jwtProperties.refreshTokenTtl()),
                now
        );
        refreshTokenRepository.save(refreshToken);

        return new AuthTokenPair(
                accessToken,
                rawRefreshToken,
                "Bearer",
                jwtTokenService.accessTokenTtlSeconds()
        );
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getCurrentProfile(UUID userId) {
        UserAccount user = loadRequiredUser(userId);
        return toProfileResponse(user);
    }

    @Transactional
    public UserProfileResponse updateProfile(UUID userId, UpdateProfileRequest request) {
        UserAccount user = loadRequiredUser(userId);
        user.updateProfile(request.firstName(), request.lastName(), request.displayName(), clockProvider.now());
        return toProfileResponse(user);
    }

    @Transactional
    public void changePassword(UUID userId, ChangePasswordRequest request, String clientIp) {
        UserAccount user = loadRequiredUser(userId);
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new IdentityException(
                    IdentityErrorCode.INVALID_CURRENT_PASSWORD,
                    "Current password is incorrect."
            );
        }
        PasswordPolicyValidator.validate(request.newPassword(), user.getEmail());

        Instant now = clockProvider.now();
        user.changePasswordHash(passwordEncoder.encode(request.newPassword()), now);
        refreshTokenRepository.revokeAllActiveByUserId(user.getId(), "PASSWORD_CHANGED", now);

        auditRecorder.record(new AuditEventCommand(
                user.getId(),
                user.getPlatformRole().name(),
                null,
                "PASSWORD_CHANGED",
                "UserAccount",
                user.getId(),
                Map.of("refreshTokensRevoked", true),
                clientIp
        ));
    }

    private UserAccount loadRequiredUser(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new IdentityException(
                        IdentityErrorCode.INVALID_CREDENTIALS,
                        "Authenticated user account could not be found."
                ));
    }

    UserSummary toSummary(UserAccount user) {
        return new UserSummary(
                user.getId(),
                user.getEmail(),
                user.getFirstName(),
                user.getLastName(),
                user.getDisplayName(),
                user.getPlatformRole(),
                user.isEmailVerified(),
                user.getCreatedAt()
        );
    }

    private UserProfileResponse toProfileResponse(UserAccount user) {
        return new UserProfileResponse(
                user.getId(),
                user.getEmail(),
                user.getFirstName(),
                user.getLastName(),
                user.getDisplayName(),
                user.getPlatformRole(),
                user.isEmailVerified(),
                user.getLastLoginAt(),
                user.getCreatedAt(),
                user.getUpdatedAt()
        );
    }
}
