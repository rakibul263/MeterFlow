package com.meterflow.webhook.domain;

import org.springframework.stereotype.Component;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Strict URL and SSRF guard applied both at endpoint registration/update AND JIT prior to HTTP connection,
 * protecting against unsafe schemes, userinfo spoofing, localhost/private IPv4/IPv6 ranges,
 * link-local cloud metadata IPs, and DNS rebinding attacks.
 */
@Component
public class WebhookUrlValidator {

    private static final Set<String> BLOCKED_METADATA_HOSTS = Set.of(
            "metadata.google.internal",
            "metadata.goog",
            "metadata",
            "169.254.169.254",
            "169.254.170.2",
            "fd00:ec2::254"
    );

    public ValidatedTarget validate(
            String rawUrl,
            boolean requireHttps,
            boolean allowPrivateTargets,
            WebhookDnsResolver dnsResolver
    ) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new WebhookException(WebhookErrorCode.INVALID_WEBHOOK_URL, "Webhook URL must not be blank.");
        }
        String trimmed = rawUrl.trim();
        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException ex) {
            throw new WebhookException(WebhookErrorCode.INVALID_WEBHOOK_URL, "Malformed webhook URL syntax.", ex);
        }

        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        if (requireHttps) {
            if (!"https".equals(scheme)) {
                throw new WebhookException(
                        WebhookErrorCode.INVALID_WEBHOOK_URL,
                        "Webhook URL must use HTTPS when strict transport security is enabled."
                );
            }
        } else if (!"https".equals(scheme) && !"http".equals(scheme)) {
            throw new WebhookException(
                    WebhookErrorCode.INVALID_WEBHOOK_URL,
                    "Unsupported webhook URL scheme '" + scheme + "'. Only HTTPS (and HTTP in local dev) are allowed."
            );
        }

        if (uri.getRawUserInfo() != null && !uri.getRawUserInfo().isBlank()) {
            throw new WebhookException(
                    WebhookErrorCode.INVALID_WEBHOOK_URL,
                    "Webhook URL must not contain embedded user credentials."
            );
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new WebhookException(WebhookErrorCode.INVALID_WEBHOOK_URL, "Webhook URL must contain a valid host.");
        }
        String normalizedHost = stripIpv6Brackets(host.toLowerCase(Locale.ROOT));

        int port = uri.getPort();
        if (port > 65535 || port == 0 || port < -1) {
            throw new WebhookException(WebhookErrorCode.INVALID_WEBHOOK_URL, "Webhook URL contains an invalid port.");
        }

        if (BLOCKED_METADATA_HOSTS.contains(normalizedHost)) {
            throw new WebhookException(
                    WebhookErrorCode.SSRF_TARGET_REJECTED,
                    "Cloud metadata target host '" + normalizedHost + "' is strictly prohibited."
            );
        }

        if (!allowPrivateTargets && ("localhost".equals(normalizedHost) || normalizedHost.endsWith(".localhost")
                || normalizedHost.endsWith(".local") || normalizedHost.endsWith(".internal"))) {
            throw new WebhookException(
                    WebhookErrorCode.SSRF_TARGET_REJECTED,
                    "Local/internal hostname '" + normalizedHost + "' is blocked by SSRF policy."
            );
        }

        List<InetAddress> resolved;
        try {
            resolved = dnsResolver.resolveAll(normalizedHost);
        } catch (UnknownHostException ex) {
            throw new WebhookException(
                    WebhookErrorCode.SSRF_TARGET_REJECTED,
                    "Unable to resolve webhook destination host '" + normalizedHost + "'.",
                    ex
            );
        }
        if (resolved == null || resolved.isEmpty()) {
            throw new WebhookException(
                    WebhookErrorCode.SSRF_TARGET_REJECTED,
                    "Destination host '" + normalizedHost + "' resolved to zero IP addresses."
            );
        }

        for (InetAddress address : resolved) {
            validateResolvedAddress(address, allowPrivateTargets);
        }

        return new ValidatedTarget(uri, normalizedHost, resolved);
    }

    public void validateResolvedAddress(InetAddress address, boolean allowPrivateTargets) {
        if (address == null) {
            throw new WebhookException(WebhookErrorCode.SSRF_TARGET_REJECTED, "Resolved address was null.");
        }

        byte[] rawBytes = address.getAddress();
        if (address instanceof Inet6Address && isIpv4MappedIpv6(rawBytes)) {
            byte[] embeddedV4 = new byte[]{rawBytes[12], rawBytes[13], rawBytes[14], rawBytes[15]};
            try {
                InetAddress v4 = InetAddress.getByAddress(embeddedV4);
                validateResolvedAddress(v4, allowPrivateTargets);
                return;
            } catch (UnknownHostException ignored) {
                throw new WebhookException(WebhookErrorCode.SSRF_TARGET_REJECTED, "Invalid IPv4-mapped IPv6 address.");
            }
        }

        // Cloud metadata link-local range 169.254.0.0/16 & IPv6 fe80::/10 always blocked
        if (address.isLinkLocalAddress() || address.isMulticastAddress() || address.isAnyLocalAddress()) {
            throw new WebhookException(
                    WebhookErrorCode.SSRF_TARGET_REJECTED,
                    "Destination resolves to blocked link-local, multicast, or unspecified address "
                            + address.getHostAddress() + "."
            );
        }

        if (!allowPrivateTargets) {
            if (address.isLoopbackAddress() || address.isSiteLocalAddress()) {
                throw new WebhookException(
                        WebhookErrorCode.SSRF_TARGET_REJECTED,
                        "Destination resolves to blocked loopback or private address "
                                + address.getHostAddress() + "."
                );
            }
            if (address instanceof Inet4Address && isRestrictedIpv4(rawBytes)) {
                throw new WebhookException(
                        WebhookErrorCode.SSRF_TARGET_REJECTED,
                        "Destination resolves to reserved/CGNAT IPv4 range " + address.getHostAddress() + "."
                );
            }
            if (address instanceof Inet6Address && isUniqueLocalIpv6(rawBytes)) {
                throw new WebhookException(
                        WebhookErrorCode.SSRF_TARGET_REJECTED,
                        "Destination resolves to blocked IPv6 Unique Local Address " + address.getHostAddress() + "."
                );
            }
        }
    }

    private static boolean isRestrictedIpv4(byte[] bytes) {
        if (bytes.length != 4) {
            return false;
        }
        int b0 = Byte.toUnsignedInt(bytes[0]);
        int b1 = Byte.toUnsignedInt(bytes[1]);
        int b2 = Byte.toUnsignedInt(bytes[2]);
        // 0.0.0.0/8 ("this host")
        if (b0 == 0) return true;
        // 100.64.0.0/10 (Carrier-Grade NAT RFC 6598)
        if (b0 == 100 && b1 >= 64 && b1 <= 127) return true;
        // 169.254.0.0/16 (Link-local / Cloud metadata)
        if (b0 == 169 && b1 == 254) return true;
        // 192.0.0.0/24 & 192.0.2.0/24 (TEST-NET-1)
        if (b0 == 192 && b1 == 0 && (b2 == 0 || b2 == 2)) return true;
        // 198.18.0.0/15 (Benchmarking)
        if (b0 == 198 && (b1 == 18 || b1 == 19)) return true;
        // 198.51.100.0/24 (TEST-NET-2) & 203.0.113.0/24 (TEST-NET-3)
        if (b0 == 198 && b1 == 51 && b2 == 100) return true;
        if (b0 == 203 && b1 == 0 && b2 == 113) return true;
        // 224.0.0.0/4 - 255.255.255.255 (Multicast / Reserved / Broadcast)
        return b0 >= 224;
    }

    private static boolean isUniqueLocalIpv6(byte[] bytes) {
        if (bytes.length != 16) {
            return false;
        }
        // fc00::/7 (Unique local IPv6)
        int firstByte = Byte.toUnsignedInt(bytes[0]);
        if ((firstByte & 0xFE) == 0xFC) {
            return true;
        }
        // fec0::/10 (deprecated site-local)
        int secondByte = Byte.toUnsignedInt(bytes[1]);
        if (firstByte == 0xFE && (secondByte & 0xC0) == 0xC0) {
            return true;
        }
        // Discard / unspecified :: or ::/128
        boolean allZero = true;
        for (byte b : bytes) {
            if (b != 0) {
                allZero = false;
                break;
            }
        }
        return allZero;
    }

    private static boolean isIpv4MappedIpv6(byte[] bytes) {
        if (bytes.length != 16) {
            return false;
        }
        for (int i = 0; i < 10; i++) {
            if (bytes[i] != 0) return false;
        }
        return bytes[10] == (byte) 0xFF && bytes[11] == (byte) 0xFF;
    }

    private static String stripIpv6Brackets(String host) {
        if (host.startsWith("[") && host.endsWith("]") && host.length() > 2) {
            return host.substring(1, host.length() - 1);
        }
        return host;
    }

    public record ValidatedTarget(URI uri, String normalizedHost, List<InetAddress> resolvedAddresses) {
    }
}
