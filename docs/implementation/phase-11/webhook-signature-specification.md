# Phase 11 — Webhook Signature Specification (`HMAC-SHA256`)

## Outbound Headers
Every HTTP `POST` emitted by [WebhookHttpDispatcher.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/webhook/infrastructure/WebhookHttpDispatcher.java) includes:
- `Content-Type: application/json; charset=utf-8`
- `X-MeterFlow-Event-Id`: Canonical event UUID (`webhook_events.id`)
- `X-MeterFlow-Event-Type`: Wire event name (`invoice.finalised`, `payment.failed`, `usage.threshold_reached`)
- `X-MeterFlow-Timestamp`: Unix epoch seconds (`long`) used to sign this attempt
- `X-MeterFlow-Delivery-Id`: Delivery UUID (`webhook_deliveries.id`)
- `X-MeterFlow-Signature`: `t=<timestampEpochSeconds>,v1=<lowercaseHexDigest>`

## Canonical Signing Algorithm ([WebhookHmacSigner.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/webhook/domain/WebhookHmacSigner.java))
The MAC is calculated over the **exact UTF-8 bytes transmitted**, NEVER over re-formatted JSON:
```text
signedPayload = timestampEpochSeconds + "." + rawRequestBody
v1 = hex(HMAC-SHA256(key = plaintextWebhookSecret, message = signedPayload))
```

## Verifiable Concrete Example
- **Secret**: `whsec_9a4d7c12f8e3b056a12c34d5e6f7890123456789abcdef01`
- **Timestamp**: `1791200000`
- **Exact `rawRequestBody`**:
```json
{"eventId":"0194b1e0-1234-7000-8000-000000000101","eventType":"invoice.finalised","apiVersion":"2026-01","occurredAt":"2026-10-05T11:33:20Z","organizationId":"0194b1e0-0000-7000-8000-000000000001","resourceId":"0194b1e0-5555-7000-8000-000000000501","data":{"invoiceId":"0194b1e0-5555-7000-8000-000000000501","invoiceNumber":"INV-2026-0001","customerId":"0194b1e0-3333-7000-8000-000000000301","currency":"USD","subtotalAmount":"150.0000","taxTotalAmount":"22.5000","grandTotalAmount":"172.5000","issueDate":"2026-10-01T00:00:00Z","dueDate":"2026-10-15T00:00:00Z","finalizedAt":"2026-10-05T11:33:20Z"}}
```
- **Signed Header Value**:
```text
X-MeterFlow-Signature: t=1791200000,v1=66adac8a082b19c918abb31c4eb7399a1a79c3642893759680f71807782f7735
```

## Receiver Verification Reference (Java — Constant-Time + Timestamp Replay Window)
```java
// 1. Parse `t` and `v1` from X-MeterFlow-Signature over raw HTTP request bytes (never re-serialized POJOs!)
// 2. Reject if |nowEpochSeconds - t| > 300 seconds (default signature tolerance: PT5M)
// 3. Recompute HMAC-SHA256 over t + "." + rawBody
// 4. Compare using MessageDigest.isEqual(expectedBytes, actualBytes)
// See com.meterflow.webhook.domain.WebhookHmacSigner#verifySignature
```
Any whitespace edit or JSON key reordering alters the raw byte digest and is rejected in `WebhookDomainAndSsrfSecurityTest`. During secret rotation `GRACE` windows, receivers should test the active secret and grace secret in constant time before rejecting.
