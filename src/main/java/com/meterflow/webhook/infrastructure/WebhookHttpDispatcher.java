package com.meterflow.webhook.infrastructure;

import com.meterflow.webhook.api.WebhookFailureCategory;
import com.meterflow.webhook.domain.WebhookDnsResolver;
import com.meterflow.webhook.domain.WebhookException;
import com.meterflow.webhook.domain.WebhookUrlValidator;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

/**
 * Hardened outbound HTTP client enforcing JIT DNS-rebinding & SSRF checks immediately before dispatch,
 * disabled redirects ({@link HttpClient.Redirect#NEVER}), strict connect/read timeouts, and
 * bounded response body reading.
 */
@Component
public class WebhookHttpDispatcher implements WebhookHttpTransport {

    private final WebhookUrlValidator urlValidator;
    private final WebhookDnsResolver dnsResolver;

    public WebhookHttpDispatcher(WebhookUrlValidator urlValidator, WebhookDnsResolver dnsResolver) {
        this.urlValidator = urlValidator;
        this.dnsResolver = dnsResolver;
    }

    @Override
    public TransportResult dispatch(TransportRequest request) {
        long startNanos = System.nanoTime();
        WebhookUrlValidator.ValidatedTarget target;
        try {
            // Delivery-time JIT DNS re-resolution mitigates TOCTOU / DNS-rebinding attacks
            target = urlValidator.validate(
                    request.url(), request.requireHttps(), request.allowPrivateTargets(), dnsResolver);
        } catch (WebhookException ex) {
            return new TransportResult(
                    null,
                    WebhookFailureCategory.SSRF_BLOCKED,
                    null,
                    null,
                    elapsedMs(startNanos),
                    ex.getMessage()
            );
        }

        Duration connectTimeout = request.connectTimeout() != null ? request.connectTimeout() : Duration.ofSeconds(3);
        Duration readTimeout = request.readTimeout() != null ? request.readTimeout() : Duration.ofSeconds(5);
        int maxBytes = Math.max(256, request.maxResponseBytes());

        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        HttpRequest httpRequest = HttpRequest.newBuilder(target.uri())
                .timeout(readTimeout)
                .header("Content-Type", "application/json; charset=utf-8")
                .header("User-Agent", "MeterFlow-Webhooks/1.0")
                .header("X-MeterFlow-Event-Id", request.eventId().toString())
                .header("X-MeterFlow-Event-Type", request.eventType().wireName())
                .header("X-MeterFlow-Timestamp", String.valueOf(request.timestampEpochSeconds()))
                .header("X-MeterFlow-Signature", request.signatureHeader())
                .header("X-MeterFlow-Delivery-Id", request.deliveryId().toString())
                .POST(HttpRequest.BodyPublishers.ofString(request.rawPayload(), StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<InputStream> response = client.send(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
            int statusCode = response.statusCode();
            String excerpt = readBoundedSanitizedBody(response.body(), maxBytes);
            Long retryAfterSeconds = parseRetryAfterSeconds(response);
            long elapsed = elapsedMs(startNanos);

            if (statusCode >= 300 && statusCode <= 399) {
                return new TransportResult(
                        statusCode,
                        WebhookFailureCategory.REDIRECT_BLOCKED,
                        excerpt,
                        null,
                        elapsed,
                        "HTTP redirect (" + statusCode + ") rejected by webhook SSRF policy."
                );
            }
            return new TransportResult(
                    statusCode,
                    WebhookFailureCategory.NONE,
                    excerpt,
                    retryAfterSeconds,
                    elapsed,
                    null
            );
        } catch (HttpTimeoutException ex) {
            return new TransportResult(
                    null,
                    WebhookFailureCategory.TIMEOUT,
                    null,
                    null,
                    elapsedMs(startNanos),
                    ex.getMessage() != null ? ex.getMessage() : "Webhook HTTP request timed out"
            );
        } catch (IOException ex) {
            return new TransportResult(
                    null,
                    WebhookFailureCategory.CONNECTION_ERROR,
                    null,
                    null,
                    elapsedMs(startNanos),
                    ex.getMessage() != null ? ex.getMessage() : "Webhook connection failure"
            );
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new TransportResult(
                    null,
                    WebhookFailureCategory.CONNECTION_ERROR,
                    null,
                    null,
                    elapsedMs(startNanos),
                    "Webhook delivery thread interrupted"
            );
        }
    }

    private static String readBoundedSanitizedBody(InputStream stream, int maxBytes) throws IOException {
        if (stream == null) {
            return null;
        }
        try (InputStream in = stream) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(1024, maxBytes));
            byte[] buf = new byte[Math.min(1024, maxBytes)];
            int total = 0;
            int read;
            while (total < maxBytes && (read = in.read(buf, 0, Math.min(buf.length, maxBytes - total))) != -1) {
                out.write(buf, 0, read);
                total += read;
            }
            if (total == 0) {
                return null;
            }
            String raw = out.toString(StandardCharsets.UTF_8);
            String cleaned = raw.replaceAll("[\\p{Cntrl}&&[^\n\t ]]", " ").trim();
            return cleaned.length() > maxBytes ? cleaned.substring(0, maxBytes) : cleaned;
        }
    }

    private static Long parseRetryAfterSeconds(HttpResponse<?> response) {
        Optional<String> header = response.headers().firstValue("Retry-After");
        if (header.isEmpty()) {
            return null;
        }
        try {
            long seconds = Long.parseLong(header.get().trim());
            return seconds > 0 ? seconds : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }
}
