package com.meterflow;

import com.meterflow.customer.domain.SlugGenerator;
import com.meterflow.identity.application.JwtTokenService;
import com.meterflow.identity.domain.EmailNormalizer;
import com.meterflow.identity.domain.IdentityException;
import com.meterflow.identity.domain.PasswordPolicyValidator;
import com.meterflow.identity.domain.TokenHasher;
import com.meterflow.identity.domain.UserAccount;
import com.meterflow.identity.infrastructure.UserAccountJpaRepository;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.identity.application.MeterFlowJwtProperties;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for identity normalization, BCrypt hashing, password policy, token hashing,
 * organization slug generation, and deterministic JWT validation.
 */
class IdentityDomainTest {

    @Test
    void emailNormalizerTrimsAndLowercases() {
        assertThat(EmailNormalizer.normalize("  Alice.Example+Billing@Acme.IO "))
                .isEqualTo("alice.example+billing@acme.io");
    }

    @Test
    void passwordPolicyRejectsWeakOrEmailContainingPasswords() {
        assertThatThrownBy(() -> PasswordPolicyValidator.validate("short", "alice@acme.io"))
                .isInstanceOf(IdentityException.class);
        assertThatThrownBy(() -> PasswordPolicyValidator.validate("password1234", "alice@acme.io"))
                .isInstanceOf(IdentityException.class);
        assertThatThrownBy(() -> PasswordPolicyValidator.validate("aaaaaaaaaaaa", "alice@acme.io"))
                .isInstanceOf(IdentityException.class);
        assertThatThrownBy(() -> PasswordPolicyValidator.validate("my-alice-secret-pass", "alice@acme.io"))
                .isInstanceOf(IdentityException.class);

        PasswordPolicyValidator.validate("Correct-Horse-Battery-99!", "alice@acme.io");
    }

    @Test
    void bcryptEncoderStrength12HashesAndMatchesWithoutStoringPlaintext() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
        String raw = "StrongPassphrase!2026";
        String hash = encoder.encode(raw);

        assertThat(hash).startsWith("$2a$12$").isNotEqualTo(raw);
        assertThat(encoder.matches(raw, hash)).isTrue();
        assertThat(encoder.matches("WrongPassphrase!2026", hash)).isFalse();
    }

    @Test
    void refreshTokenHashIsDeterministicSha256AndOpaqueTokensDiffer() {
        String t1 = TokenHasher.generateOpaqueRefreshToken();
        String t2 = TokenHasher.generateOpaqueRefreshToken();

        assertThat(t1).startsWith("mf_rt_").isNotEqualTo(t2);
        assertThat(TokenHasher.sha256Hex(t1)).hasSize(64).isEqualTo(TokenHasher.sha256Hex(t1));
        assertThat(TokenHasher.sha256Hex(t1)).isNotEqualTo(TokenHasher.sha256Hex(t2));
    }

    @Test
    void slugGeneratorHandlesUnicodeAndPunctuation() {
        assertThat(SlugGenerator.fromName("Acme AI & Co. (BD) Ltd!")).isEqualTo("acme-ai-co-bd-ltd");
        assertThat(SlugGenerator.normalizeExplicit("  Cloud-API-01 ")).isEqualTo("cloud-api-01");
    }

    @Test
    void jwtTokenValidatesSignatureIssuerAudienceAndDeterministicExpiry() {
        AtomicReference<Instant> clockRef = new AtomicReference<>(Instant.parse("2026-12-08T10:00:00Z"));
        ClockProvider clock = clockRef::get;

        MeterFlowJwtProperties props = new MeterFlowJwtProperties(
                "unit-test-secret-signing-key-at-least-32-chars-long",
                "https://meterflow.dev",
                "meterflow-api",
                Duration.ofMinutes(15),
                Duration.ofDays(7)
        );

        UUID userId = UUID.randomUUID();
        UserAccount user = new UserAccount(
                userId,
                "alice@acme.io",
                "hashed",
                "Alice",
                "Smith",
                "Alice Smith",
                PlatformRole.USER,
                clock.now()
        );

        UserAccountJpaRepository repo = mock(UserAccountJpaRepository.class);
        when(repo.findById(userId)).thenReturn(Optional.of(user));

        JwtTokenService jwtService = new JwtTokenService(props, clock, repo);
        String token = jwtService.issueAccessToken(user);

        Optional<AuthenticatedActor> valid = jwtService.authenticateBearerToken(token);
        assertThat(valid).isPresent();
        assertThat(valid.get().userId()).isEqualTo(userId);
        assertThat(valid.get().platformRole()).isEqualTo(PlatformRole.USER);

        // Tampered token rejected
        String tampered = token.substring(0, token.length() - 4) + "xxxx";
        assertThat(jwtService.authenticateBearerToken(tampered)).isEmpty();

        // Unsigned alg=none token rejected
        String algNone = "eyJhbGciOiJub25lIn0.eyJzdWIiOiIxMjMifQ.";
        assertThat(jwtService.authenticateBearerToken(algNone)).isEmpty();

        // Wrong issuer rejected by separate decoder
        MeterFlowJwtProperties otherIssuer = new MeterFlowJwtProperties(
                props.secret(),
                "https://attacker.example",
                props.audience(),
                props.accessTokenTtl(),
                props.refreshTokenTtl()
        );
        JwtTokenService otherIssuerService = new JwtTokenService(otherIssuer, clock, repo);
        assertThat(otherIssuerService.authenticateBearerToken(token)).isEmpty();

        // Advance clock past 15m TTL -> expired token rejected
        clockRef.set(Instant.parse("2026-12-08T10:15:01Z"));
        assertThat(jwtService.authenticateBearerToken(token)).isEmpty();
    }

    @Test
    void partialProfileUpdatePreservesCustomDisplayNameWhenOmitted() {
        Instant t0 = Instant.parse("2026-12-08T10:00:00Z");
        UserAccount user = new UserAccount(
                UUID.randomUUID(),
                "alice@acme.io",
                "hashed",
                "Alice",
                "Smith",
                "Alice S.",
                PlatformRole.USER,
                t0
        );

        user.updateProfile("Alicia", null, null, t0.plusSeconds(60));
        assertThat(user.getFirstName()).isEqualTo("Alicia");
        assertThat(user.getLastName()).isEqualTo("Smith");
        assertThat(user.getDisplayName()).isEqualTo("Alice S.");

        user.updateProfile(null, null, "  Ali S.  ", t0.plusSeconds(120));
        assertThat(user.getDisplayName()).isEqualTo("Ali S.");
    }
}
