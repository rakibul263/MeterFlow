package com.meterflow.webhook.infrastructure;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;

/**
 * Authenticated AES-256-GCM encryptor for storing webhook HMAC signing secrets at rest
 * using a configuration-supplied master key with zero hardcoded production key material.
 */
@Component
public class AesGcmSecretEncryptor {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int IV_LENGTH_BYTES = 12;
    private static final int TAG_LENGTH_BITS = 128;
    private static final String VERSION_PREFIX = "v1:";

    private final SecretKey masterKey;
    private final SecureRandom secureRandom = new SecureRandom();

    public AesGcmSecretEncryptor(@Value("${meterflow.webhook.secret-encryption-key}") String rawMasterKey) {
        if (rawMasterKey == null || rawMasterKey.isBlank() || rawMasterKey.length() < 32) {
            throw new IllegalArgumentException(
                    "meterflow.webhook.secret-encryption-key must be configured with at least 32 characters.");
        }
        try {
            byte[] keyBytes = MessageDigest.getInstance("SHA-256")
                    .digest(rawMasterKey.getBytes(StandardCharsets.UTF_8));
            this.masterKey = new SecretKeySpec(keyBytes, "AES");
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed initializing AES-256-GCM master key", ex);
        }
    }

    public String encrypt(String plaintextSecret) {
        Objects.requireNonNull(plaintextSecret, "plaintextSecret must not be null");
        byte[] iv = new byte[IV_LENGTH_BYTES];
        secureRandom.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, masterKey, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintextSecret.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);
            return VERSION_PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed encrypting webhook signing secret", ex);
        }
    }

    public String decrypt(String encryptedValue) {
        Objects.requireNonNull(encryptedValue, "encryptedValue must not be null");
        if (!encryptedValue.startsWith(VERSION_PREFIX)) {
            throw new IllegalArgumentException("Unsupported encrypted secret format.");
        }
        byte[] combined = Base64.getDecoder().decode(encryptedValue.substring(VERSION_PREFIX.length()));
        if (combined.length <= IV_LENGTH_BYTES) {
            throw new IllegalArgumentException("Corrupted encrypted secret payload.");
        }
        byte[] iv = new byte[IV_LENGTH_BYTES];
        byte[] ciphertext = new byte[combined.length - IV_LENGTH_BYTES];
        System.arraycopy(combined, 0, iv, 0, IV_LENGTH_BYTES);
        System.arraycopy(combined, IV_LENGTH_BYTES, ciphertext, 0, ciphertext.length);
        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, masterKey, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] plain = cipher.doFinal(ciphertext);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed decrypting webhook signing secret", ex);
        }
    }
}
