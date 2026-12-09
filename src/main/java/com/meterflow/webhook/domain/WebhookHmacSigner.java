package com.meterflow.webhook.domain;

import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Canonical HMAC-SHA256 signer and constant-time verifier over exact raw bytes:
 * {@code signedPayload = timestampEpochSeconds + "." + rawRequestBody}.
 */
@Component
public class WebhookHmacSigner {

    private static final String HMAC_SHA256 = "HmacSHA256";

    public String computeHmacHex(String signingSecret, long timestampEpochSeconds, String rawRequestBody) {
        Objects.requireNonNull(signingSecret, "signingSecret is required");
        Objects.requireNonNull(rawRequestBody, "rawRequestBody is required");
        String signedPayload = timestampEpochSeconds + "." + rawRequestBody;
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(signingSecret.getBytes(StandardCharsets.UTF_8), HMAC_SHA256));
            byte[] digest = mac.doFinal(signedPayload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed computing HMAC-SHA256 webhook signature", ex);
        }
    }

    public String formatSignatureHeader(String signingSecret, long timestampEpochSeconds, String rawRequestBody) {
        String hex = computeHmacHex(signingSecret, timestampEpochSeconds, rawRequestBody);
        return "t=" + timestampEpochSeconds + ",v1=" + hex;
    }

    /**
     * Reference receiver-side constant-time verification enforcing timestamp freshness tolerance
     * and {@link MessageDigest#isEqual(byte[], byte[])} comparison.
     */
    public VerificationResult verifySignature(
            String signingSecret,
            String signatureHeader,
            String rawRequestBody,
            long currentEpochSeconds,
            long maxToleranceSeconds
    ) {
        if (signingSecret == null || signingSecret.isBlank()
                || signatureHeader == null || signatureHeader.isBlank()
                || rawRequestBody == null) {
            return new VerificationResult(false, "MISSING_INPUT");
        }

        Long headerTimestamp = null;
        String receivedV1Hex = null;
        for (String part : signatureHeader.split(",")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length != 2) continue;
            if ("t".equals(kv[0].trim())) {
                try {
                    headerTimestamp = Long.parseLong(kv[1].trim());
                } catch (NumberFormatException ignored) {
                    return new VerificationResult(false, "INVALID_TIMESTAMP");
                }
            } else if ("v1".equals(kv[0].trim())) {
                receivedV1Hex = kv[1].trim();
            }
        }

        if (headerTimestamp == null || receivedV1Hex == null || receivedV1Hex.isBlank()) {
            return new VerificationResult(false, "MALFORMED_SIGNATURE_HEADER");
        }

        long delta = Math.abs(currentEpochSeconds - headerTimestamp);
        if (delta > maxToleranceSeconds) {
            return new VerificationResult(false, "TIMESTAMP_OUTSIDE_TOLERANCE");
        }

        String expectedHex = computeHmacHex(signingSecret, headerTimestamp, rawRequestBody);
        byte[] expectedBytes = expectedHex.getBytes(StandardCharsets.UTF_8);
        byte[] actualBytes = receivedV1Hex.getBytes(StandardCharsets.UTF_8);
        boolean matched = MessageDigest.isEqual(expectedBytes, actualBytes);
        return matched
                ? new VerificationResult(true, "VALID")
                : new VerificationResult(false, "SIGNATURE_MISMATCH");
    }

    public record VerificationResult(boolean valid, String reason) {
    }
}
