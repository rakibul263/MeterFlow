package com.meterflow.webhook;

import com.meterflow.webhook.api.WebhookDeliveryStatus;
import com.meterflow.webhook.api.WebhookEventType;
import com.meterflow.webhook.api.WebhookFailureCategory;
import com.meterflow.webhook.api.WebhookRetryDecision;
import com.meterflow.webhook.domain.WebhookDeliveryStateMachine;
import com.meterflow.webhook.domain.WebhookDnsResolver;
import com.meterflow.webhook.domain.WebhookErrorCode;
import com.meterflow.webhook.domain.WebhookException;
import com.meterflow.webhook.domain.WebhookHmacSigner;
import com.meterflow.webhook.domain.WebhookRetryPolicy;
import com.meterflow.webhook.domain.WebhookSecretGenerator;
import com.meterflow.webhook.domain.WebhookUrlValidator;
import com.meterflow.webhook.infrastructure.AesGcmSecretEncryptor;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookDomainAndSsrfSecurityTest {

    private final WebhookHmacSigner hmacSigner = new WebhookHmacSigner();
    private final WebhookUrlValidator urlValidator = new WebhookUrlValidator();
    private final WebhookRetryPolicy retryPolicy = new WebhookRetryPolicy();
    private final WebhookDeliveryStateMachine stateMachine = new WebhookDeliveryStateMachine();

    @Test
    void hmacSignerSignsRawPayloadCanonicallyAndRejectsTamperingAndReplayTimestamps() {
        String secret = WebhookSecretGenerator.generateSecret();
        assertThat(secret).startsWith("whsec_").hasSize(6 + 48);
        assertThat(WebhookSecretGenerator.extractPrefix(secret)).isEqualTo(secret.substring(0, 12));

        long signedAt = 1780000000L;
        String rawPayload = "{\"eventId\":\"evt-1\",\"amount\":\"42.5000\"}";
        String signatureHeader = hmacSigner.formatSignatureHeader(secret, signedAt, rawPayload);

        assertThat(signatureHeader).startsWith("t=1780000000,v1=");
        assertThat(hmacSigner.verifySignature(secret, signatureHeader, rawPayload, signedAt + 60, 300).valid())
                .isTrue();

        // Whitespace mutation invalidates signature over raw body bytes
        var whitespaceTamper = hmacSigner.verifySignature(
                secret, signatureHeader, "{\"eventId\": \"evt-1\", \"amount\": \"42.5000\"}", signedAt + 10, 300);
        assertThat(whitespaceTamper.valid()).isFalse();
        assertThat(whitespaceTamper.reason()).isEqualTo("SIGNATURE_MISMATCH");

        // Replay outside 5-minute tolerance fails even with valid cryptographic MAC
        var expired = hmacSigner.verifySignature(secret, signatureHeader, rawPayload, signedAt + 301, 300);
        assertThat(expired.valid()).isFalse();
        assertThat(expired.reason()).isEqualTo("TIMESTAMP_OUTSIDE_TOLERANCE");

        var wrongSecret = hmacSigner.verifySignature("whsec_wrong", signatureHeader, rawPayload, signedAt + 5, 300);
        assertThat(wrongSecret.valid()).isFalse();
        assertThat(wrongSecret.reason()).isEqualTo("SIGNATURE_MISMATCH");
    }

    @Test
    void aesGcmEncryptorRoundTripsAndRejectsTamperedCiphertextOrShortKeys() {
        assertThatThrownBy(() -> new AesGcmSecretEncryptor("short-master-key"))
                .isInstanceOf(IllegalArgumentException.class);

        AesGcmSecretEncryptor encryptor = new AesGcmSecretEncryptor(
                "prod-like-master-key-exceeding-thirty-two-bytes-length"
        );
        String plaintext = WebhookSecretGenerator.generateSecret();
        String encryptedA = encryptor.encrypt(plaintext);
        String encryptedB = encryptor.encrypt(plaintext);

        assertThat(encryptedA).startsWith("v1:").isNotEqualTo(encryptedB);
        assertThat(encryptor.decrypt(encryptedA)).isEqualTo(plaintext);
        assertThat(encryptor.decrypt(encryptedB)).isEqualTo(plaintext);

        // Flip a ciphertext byte before any trailing base64 padding to trigger AES-GCM AEAD tag check
        int idx = 10;
        char orig = encryptedA.charAt(idx);
        char flipped = (orig == 'A') ? 'B' : 'A';
        String tampered = encryptedA.substring(0, idx) + flipped + encryptedA.substring(idx + 1);
        assertThatThrownBy(() -> encryptor.decrypt(tampered))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void urlValidatorEnforcesHttpsAndBlocksAllSsrfTargetsAndDnsRebinding() {
        WebhookDnsResolver publicResolver = host -> List.of(InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34}));

        var valid = urlValidator.validate("https://hooks.customer.example/meterflow", true, false, publicResolver);
        assertThat(valid.normalizedHost()).isEqualTo("hooks.customer.example");

        // Require HTTPS when enabled
        assertThatThrownBy(() -> urlValidator.validate("http://hooks.customer.example/meterflow", true, false, publicResolver))
                .isInstanceOf(WebhookException.class)
                .extracting(e -> ((WebhookException) e).getErrorCode())
                .isEqualTo(WebhookErrorCode.INVALID_WEBHOOK_URL);

        // Reject unsupported schemes and embedded userinfo
        assertThatThrownBy(() -> urlValidator.validate("ftp://hooks.customer.example/hook", false, true, publicResolver))
                .isInstanceOf(WebhookException.class);
        assertThatThrownBy(() -> urlValidator.validate("https://user:pass@hooks.customer.example/hook", true, false, publicResolver))
                .isInstanceOf(WebhookException.class);

        // Reject localhost, .internal, cloud metadata hostnames & IPs
        for (String blockedUrl : List.of(
                "https://localhost/hook",
                "https://billing.internal/hook",
                "https://metadata.google.internal/computeMetadata/v1/",
                "https://169.254.169.254/latest/meta-data",
                "https://169.254.170.2/v2/credentials"
        )) {
            assertThatThrownBy(() -> urlValidator.validate(blockedUrl, true, false, publicResolver))
                    .isInstanceOf(WebhookException.class)
                    .extracting(e -> ((WebhookException) e).getErrorCode())
                    .isEqualTo(WebhookErrorCode.SSRF_TARGET_REJECTED);
        }

        // Reject private, loopback, CGNAT, and IPv6 ULA/mapped resolved IPs (anti-DNS-rebinding)
        List<byte[]> restrictedAddresses = List.of(
                new byte[]{127, 0, 0, 1},                                // Loopback
                new byte[]{10, 0, 0, 15},                                // RFC 1918 Class A
                new byte[]{(byte) 172, 16, 12, 4},                       // RFC 1918 Class B
                new byte[]{(byte) 192, (byte) 168, 1, 50},               // RFC 1918 Class C
                new byte[]{100, 64, 0, 1},                               // RFC 6598 CGNAT
                new byte[]{(byte) 169, (byte) 254, (byte) 169, (byte) 254}, // AWS/GCP Metadata
                new byte[]{0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1}, // IPv6 ::1
                new byte[]{(byte) 0xfc, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1}, // IPv6 ULA fc00::1
                new byte[]{0, 0, 0, 0, 0, 0, 0, 0, 0, 0, (byte) 0xff, (byte) 0xff, 127, 0, 0, 1} // ::ffff:127.0.0.1
        );
        for (byte[] addrBytes : restrictedAddresses) {
            WebhookDnsResolver maliciousResolver = host -> List.of(InetAddress.getByAddress(addrBytes));
            assertThatThrownBy(() -> urlValidator.validate("https://rebind.attacker.example/hook", true, false, maliciousResolver))
                    .isInstanceOf(WebhookException.class)
                    .extracting(e -> ((WebhookException) e).getErrorCode())
                    .isEqualTo(WebhookErrorCode.SSRF_TARGET_REJECTED);
        }

        // Link-local 169.254.169.254 remains blocked even when allowPrivateTargets=true (dev mode)
        WebhookDnsResolver metadataResolver = host -> List.of(InetAddress.getByAddress(
                new byte[]{(byte) 169, (byte) 254, (byte) 169, (byte) 254}));
        assertThatThrownBy(() -> urlValidator.validate("http://metadata.example/hook", false, true, metadataResolver))
                .isInstanceOf(WebhookException.class)
                .extracting(e -> ((WebhookException) e).getErrorCode())
                .isEqualTo(WebhookErrorCode.SSRF_TARGET_REJECTED);

        // Unknown host fails with SSRF_TARGET_REJECTED
        WebhookDnsResolver nxDomainResolver = host -> {
            throw new UnknownHostException(host);
        };
        assertThatThrownBy(() -> urlValidator.validate("https://missing.example/hook", true, false, nxDomainResolver))
                .isInstanceOf(WebhookException.class)
                .extracting(e -> ((WebhookException) e).getErrorCode())
                .isEqualTo(WebhookErrorCode.SSRF_TARGET_REJECTED);
    }

    @Test
    void retryPolicyClassifiesResponsesAppliesBackoffScheduleAndClampsRetryAfter() {
        Instant now = Instant.parse("2026-10-01T12:00:00Z");

        // 2xx succeeds immediately
        var ok = retryPolicy.evaluateOutcome(1, 7, 204, WebhookFailureCategory.NONE, null, null, 1, 86400, now);
        assertThat(ok.decision()).isEqualTo(WebhookRetryDecision.SUCCEEDED);

        // 4xx (non-429) fails permanently without retrying
        var clientErr = retryPolicy.evaluateOutcome(1, 7, 400, WebhookFailureCategory.NONE, null, null, 1, 86400, now);
        assertThat(clientErr.decision()).isEqualTo(WebhookRetryDecision.FAILED_PERMANENTLY);
        assertThat(clientErr.category()).isEqualTo(WebhookFailureCategory.HTTP_4XX);
        assertThat(clientErr.nextRetryAt()).isNull();

        // 3xx redirect rejected permanently
        var redirectErr = retryPolicy.evaluateOutcome(1, 7, 302, WebhookFailureCategory.NONE, null, null, 1, 86400, now);
        assertThat(redirectErr.decision()).isEqualTo(WebhookRetryDecision.FAILED_PERMANENTLY);
        assertThat(redirectErr.category()).isEqualTo(WebhookFailureCategory.REDIRECT_BLOCKED);

        // 5xx schedules exponential backoff: 60s, 300s, 900s, 3600s, 21600s, 86400s
        long[] expectedOffsets = {60L, 300L, 900L, 3600L, 21600L, 86400L};
        for (int attempt = 1; attempt <= 6; attempt++) {
            var retry = retryPolicy.evaluateOutcome(attempt, 7, 503, WebhookFailureCategory.NONE, null, null, 1, 86400, now);
            assertThat(retry.decision()).isEqualTo(WebhookRetryDecision.RETRY_SCHEDULED);
            assertThat(retry.nextRetryAt()).isEqualTo(now.plusSeconds(expectedOffsets[attempt - 1]));
        }

        // Attempt 7 reaches maxAttempts -> permanent failure
        var exhausted = retryPolicy.evaluateOutcome(7, 7, 503, WebhookFailureCategory.NONE, null, null, 1, 86400, now);
        assertThat(exhausted.decision()).isEqualTo(WebhookRetryDecision.FAILED_PERMANENTLY);

        // 429 Retry-After respected and clamped to max 86400s
        var rateLimited = retryPolicy.evaluateOutcome(1, 7, 429, WebhookFailureCategory.NONE, 120L, null, 1, 86400, now);
        assertThat(rateLimited.decision()).isEqualTo(WebhookRetryDecision.RETRY_SCHEDULED);
        assertThat(rateLimited.nextRetryAt()).isEqualTo(now.plusSeconds(120));

        var clampedRateLimit = retryPolicy.evaluateOutcome(1, 7, 429, WebhookFailureCategory.NONE, 999999L, null, 1, 86400, now);
        assertThat(clampedRateLimit.nextRetryAt()).isEqualTo(now.plusSeconds(86400));

        // Wire names verify canonical strings
        assertThat(WebhookEventType.fromWireName("invoice.finalised")).isEqualTo(WebhookEventType.INVOICE_FINALISED);
        assertThat(WebhookEventType.fromWireName("payment.failed")).isEqualTo(WebhookEventType.PAYMENT_FAILED);
        assertThat(WebhookEventType.fromWireName("usage.threshold_reached")).isEqualTo(WebhookEventType.USAGE_THRESHOLD_REACHED);
    }

    @Test
    void stateMachineRejectsIllegalDeliveryStateTransitions() {
        assertThat(stateMachine.isTransitionAllowed(WebhookDeliveryStatus.PENDING, WebhookDeliveryStatus.PROCESSING)).isTrue();
        assertThat(stateMachine.isTransitionAllowed(WebhookDeliveryStatus.PROCESSING, WebhookDeliveryStatus.SUCCEEDED)).isTrue();
        assertThat(stateMachine.isTransitionAllowed(WebhookDeliveryStatus.FAILED_PERMANENTLY, WebhookDeliveryStatus.PROCESSING)).isTrue();
        assertThat(stateMachine.isTransitionAllowed(WebhookDeliveryStatus.PENDING, WebhookDeliveryStatus.SUCCEEDED)).isFalse();

        assertThatThrownBy(() -> stateMachine.assertTransitionAllowed(
                WebhookDeliveryStatus.PENDING, WebhookDeliveryStatus.SUCCEEDED))
                .isInstanceOf(WebhookException.class)
                .extracting(e -> ((WebhookException) e).getErrorCode())
                .isEqualTo(WebhookErrorCode.INVALID_STATE_TRANSITION);
    }
}
