# Phase 11 — Webhook Security, Secret Encryption, & SSRF Protection

## 1. Signing Secret Storage & Rotation ([AesGcmSecretEncryptor.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/webhook/infrastructure/AesGcmSecretEncryptor.java))
- Secrets use prefix `whsec_` + 48 hex chars (`WebhookSecretGenerator`).
- Plaintext is returned **only once** inside `WebhookEndpointCreatedResponse` on `POST /api/v1/customer/webhook-endpoints` and `POST .../rotate-secret`. Standard read/list DTOs (`WebhookEndpointResponse`) expose only `activeSecretPrefix` (first 12 chars) and `activeSecretVersion`.
- Storage format: `v1:<base64(12-byte random IV + ciphertext + 128-bit GCM auth tag)>`, keyed via SHA-256 of `meterflow.webhook.secret-encryption-key` (`>= 32` chars enforced at startup via `@Validated`).
- Production (`application-prod.yml`) binds `METERFLOW_WEBHOOK_ENCRYPTION_KEY` without any fallback literal.
- Rotation (`rotateSecret`) marks previous `ACTIVE` secret as `GRACE` until `graceHours` (default `P1D`) unless `revokePreviousImmediately = true`. In-flight retries pinned to `signing_secret_id` still sign while in `GRACE`, while manual replays always use current `ACTIVE` secret.

## 2. SSRF & Anti-DNS-Rebinding Controls ([WebhookUrlValidator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/webhook/domain/WebhookUrlValidator.java))
Applied at **both** endpoint creation/update AND Just-In-Time inside `WebhookHttpDispatcher.dispatch()` right before TCP connect:
1. **Protocol**: Requires `https://` when `meterflow.webhook.security.require-https = true` (default in base, `prod`, `test`); rejects `ftp://`, `file://`, `javascript:`, or URLs containing `userinfo` (`user:pass@`).
2. **Hostname Blocklist**: Rejects `metadata.google.internal`, `metadata.goog`, `metadata`, `169.254.169.254`, `169.254.170.2`, `fd00:ec2::254`, plus `localhost`, `.localhost`, `.local`, `.internal`.
3. **Resolved IP Inspection (`WebhookDnsResolver`)**: Rejects:
   - Loopback (`127.0.0.0/8`, `::1`), unspecified (`0.0.0.0/8`, `::`), multicast (`224.0.0.0/4`), broadcast
   - Private RFC 1918 (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`)
   - Link-local / cloud metadata (`169.254.0.0/16`, `fe80::/10` — blocked even if `allow-private-targets=true`!)
   - CGNAT RFC 6598 (`100.64.0.0/10`), benchmarking/TEST-NET blocks
   - IPv6 Unique Local (`fc00::/7`, `fec0::/10`) and IPv4-mapped IPv6 (`::ffff:127.0.0.1`)
4. **Hardened HTTP Transport (`WebhookHttpDispatcher`)**:
   - `HttpClient.Redirect.NEVER` (`3xx` recorded as `REDIRECT_BLOCKED`, permanent fail)
   - Bounded timeouts: `connectTimeout = PT3S`, `readTimeout = PT5S`
   - Bounded response reading: truncated cleanly at `maxResponseBytes` (`4096` bytes) with zero stack trace leakage.
5. **Local Development Exception**: `application-dev.yml` and `application-local.yml` set `require-https: false` and `allow-private-targets: true` solely for loopback/Docker mock receivers (`169.254.0.0/16` remains permanently blocked). `prod` and `test` defaults enforce strict SSRF guards.
