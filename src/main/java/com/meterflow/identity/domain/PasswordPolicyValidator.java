package com.meterflow.identity.domain;

import java.util.Locale;
import java.util.Set;

/**
 * Enforces usable, high-entropy password length rules and rejects trivially guessable passwords
 * without brittle composition mandates.
 */
public final class PasswordPolicyValidator {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 128;

    private static final Set<String> COMMON_WEAK_PASSWORDS = Set.of(
            "password1234",
            "password12345",
            "123456789012",
            "qwerty123456",
            "letmein12345",
            "admin1234567",
            "meterflow123"
    );

    private PasswordPolicyValidator() {
    }

    public static void validate(String rawPassword, String normalizedEmail) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new IdentityException(IdentityErrorCode.WEAK_PASSWORD, "Password must not be blank.");
        }
        if (rawPassword.length() < MIN_LENGTH || rawPassword.length() > MAX_LENGTH) {
            throw new IdentityException(
                    IdentityErrorCode.WEAK_PASSWORD,
                    "Password must be between " + MIN_LENGTH + " and " + MAX_LENGTH + " characters."
            );
        }
        if (rawPassword.chars().distinct().count() < 4) {
            throw new IdentityException(
                    IdentityErrorCode.WEAK_PASSWORD,
                    "Password must contain at least 4 distinct characters."
            );
        }
        String lowered = rawPassword.toLowerCase(Locale.ROOT);
        if (COMMON_WEAK_PASSWORDS.contains(lowered)) {
            throw new IdentityException(
                    IdentityErrorCode.WEAK_PASSWORD,
                    "Password is too common and easily guessable."
            );
        }
        if (normalizedEmail != null) {
            int atIdx = normalizedEmail.indexOf('@');
            String localPart = atIdx > 0 ? normalizedEmail.substring(0, atIdx) : normalizedEmail;
            if (localPart.length() >= 4 && lowered.contains(localPart)) {
                throw new IdentityException(
                        IdentityErrorCode.WEAK_PASSWORD,
                        "Password must not contain your email identifier."
                );
            }
        }
    }
}
