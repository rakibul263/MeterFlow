# Phase 11 — Webhook Retry Backoff & Manual Replay Policy

## Outcome Classification ([WebhookRetryPolicy.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/webhook/domain/WebhookRetryPolicy.java))

| Response / Error | Failure Category | Attempt < 7 | Attempt = 7 (`maxAttempts`) |
|---|---|---|---|
| `200–299` | `NONE` | `SUCCEEDED` | `SUCCEEDED` |
| `429 Too Many Requests` | `HTTP_429` | `RETRY_SCHEDULED` | `FAILED_PERMANENTLY` |
| Other `400–499` | `HTTP_4XX` | `FAILED_PERMANENTLY` (no retry) | `FAILED_PERMANENTLY` |
| `300–399` | `REDIRECT_BLOCKED` | `FAILED_PERMANENTLY` (no retry) | `FAILED_PERMANENTLY` |
| `500–599` | `HTTP_5XX` | `RETRY_SCHEDULED` | `FAILED_PERMANENTLY` |
| HTTP Timeout | `TIMEOUT` | `RETRY_SCHEDULED` | `FAILED_PERMANENTLY` |
| Socket / Connect I/O Error | `CONNECTION_ERROR` | `RETRY_SCHEDULED` | `FAILED_PERMANENTLY` |
| SSRF / Rebinding Violation | `SSRF_BLOCKED` | `FAILED_PERMANENTLY` (no retry) | `FAILED_PERMANENTLY` |

## Exponential Backoff & `Retry-After` Schedule
Configured in `meterflow.webhook.delivery.retry-backoff-seconds`:
- Failed Attempt 1 -> Retry #2 in **60s (1 minute)**
- Failed Attempt 2 -> Retry #3 in **300s (5 minutes)**
- Failed Attempt 3 -> Retry #4 in **900s (15 minutes)**
- Failed Attempt 4 -> Retry #5 in **3600s (1 hour)**
- Failed Attempt 5 -> Retry #6 in **21600s (6 hours)**
- Failed Attempt 6 -> Retry #7 in **86400s (24 hours)**
- Failed Attempt 7 -> **`FAILED_PERMANENTLY`**

When an endpoint returns `429` with an integer `Retry-After` header, `computeBackoffDuration` uses that value clamped safely between `minRetryAfterSeconds` (`1s`) and `maxRetryAfterSeconds` (`86400s`), preventing unbounded retry starvation.

## Audited Manual Replay (`POST /api/v1/customer/webhook-deliveries/{deliveryId}/replay`)
- Requires `OrganizationPermission.API_INTEGRATION_MANAGE`, active endpoint (`409 ENDPOINT_INACTIVE` otherwise), delivery not actively `PROCESSING` (`409 REPLAY_INPROGRESS`), and non-blank `reason`.
- Supports `Idempotency-Key` protected by PostgreSQL advisory lock (`WH_REPLAY:<orgId>:<key>`) and partial unique index `uq_wh_replay_org_idem`. Reusing the key with different `deliveryId` or `reason` throws `409 IDEMPOTENCY_CONFLICT`.
- Preserves the **exact** original `eventId` and `rawPayload`, signs using the endpoint's current `ACTIVE` secret and fresh timestamp, executes outside TX locks, appends `webhook_delivery_attempts` (`trigger_type = MANUAL_REPLAY`), `webhook_replay_records`, and `audit_logs`.
- Manual replays against exhausted (`>= maxAttempts`) deliveries succeed on `2xx` or record `FAILED_PERMANENTLY` without re-entering infinite automatic retry loops.
