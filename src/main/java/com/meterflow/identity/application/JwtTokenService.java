package com.meterflow.identity.application;

import com.meterflow.identity.domain.UserAccount;
import com.meterflow.identity.infrastructure.UserAccountJpaRepository;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.security.AccessTokenAuthenticator;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Issues and validates HS256 JWT access tokens with strict issuer, audience, clock, and account checks.
 */
@Service
public class JwtTokenService implements AccessTokenAuthenticator {

    private final MeterFlowJwtProperties jwtProperties;
    private final ClockProvider clockProvider;
    private final UserAccountJpaRepository userRepository;
    private final JwtEncoder jwtEncoder;
    private final JwtDecoder jwtDecoder;

    public JwtTokenService(
            MeterFlowJwtProperties jwtProperties,
            ClockProvider clockProvider,
            UserAccountJpaRepository userRepository
    ) {
        this.jwtProperties = jwtProperties;
        this.clockProvider = clockProvider;
        this.userRepository = userRepository;

        byte[] secretBytes = jwtProperties.secret().getBytes(StandardCharsets.UTF_8);
        SecretKey key = new SecretKeySpec(secretBytes, "HmacSHA256");
        this.jwtEncoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));

        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtIssuerValidator(jwtProperties.issuer()),
                audienceValidator(jwtProperties.audience()),
                clockValidator(clockProvider)
        ));
        this.jwtDecoder = decoder;
    }

    public String issueAccessToken(UserAccount user) {
        Instant now = clockProvider.now();
        Instant expiresAt = now.plus(jwtProperties.accessTokenTtl());

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .id(UuidV7Generator.next().toString())
                .issuer(jwtProperties.issuer())
                .audience(List.of(jwtProperties.audience()))
                .subject(user.getId().toString())
                .issuedAt(now)
                .notBefore(now)
                .expiresAt(expiresAt)
                .claim("email", user.getEmail())
                .claim("platform_role", user.getPlatformRole().name())
                .build();

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public long accessTokenTtlSeconds() {
        return jwtProperties.accessTokenTtl().toSeconds();
    }

    @Override
    public Optional<AuthenticatedActor> authenticateBearerToken(String rawToken) {
        try {
            Jwt jwt = jwtDecoder.decode(rawToken);
            UUID userId = UUID.fromString(jwt.getSubject());
            return userRepository.findById(userId)
                    .filter(UserAccount::isActive)
                    .map(user -> new AuthenticatedActor(
                            user.getId(),
                            user.getEmail(),
                            user.getPlatformRole() != null ? user.getPlatformRole() : PlatformRole.USER
                    ));
        } catch (JwtException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    private OAuth2TokenValidator<Jwt> audienceValidator(String requiredAudience) {
        return jwt -> {
            List<String> audiences = jwt.getAudience();
            if (audiences != null && audiences.contains(requiredAudience)) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token", "Missing required audience", null));
        };
    }

    private OAuth2TokenValidator<Jwt> clockValidator(ClockProvider clock) {
        return jwt -> {
            Instant now = clock.now();
            Instant exp = jwt.getExpiresAt();
            if (exp == null || !exp.isAfter(now)) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "Access token has expired", null));
            }
            Instant nbf = jwt.getNotBefore();
            if (nbf != null && now.isBefore(nbf)) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "Access token is not active yet", null));
            }
            return OAuth2TokenValidatorResult.success();
        };
    }
}
