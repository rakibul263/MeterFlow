# Phase 11 — Webhook Delivery Lifecycle & Concurrency Model

## Delivery State Machine ([WebhookDeliveryStateMachine.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/webhook/domain/WebhookDeliveryStateMachine.java))

```mermaid
stateDiagram-v2
    [*] --> PENDING : Event Fan-Out (UNIQUE event + endpoint)
    PENDING --> PROCESSING : TX1 Claim (SKIP LOCKED, 2m lease)
    PENDING --> CANCELLED : Endpoint Deactivated

    PROCESSING --> SUCCEEDED : HTTP 2xx in TX2
    PROCESSING --> RETRY_SCHEDULED : 5xx / 429 / Timeout / IO (< 7 attempts)
    PROCESSING --> FAILED_PERMANENTLY : 4xx / 3xx / SSRF / Attempt 7 Exhausted
    PROCESSING --> RETRY_SCHEDULED : Stale Lease Reclaimed After Worker Crash

    RETRY_SCHEDULED --> PROCESSING : TX1 Re-Claim When next_retry_at <= NOW
    RETRY_SCHEDULED --> CANCELLED : Endpoint Deactivated

    FAILED_PERMANENTLY --> PROCESSING : Manual Replay Request
    SUCCEEDED --> PROCESSING : Manual Replay Request
    CANCELLED --> PROCESSING : Manual Replay After Reactivation
```

## Concurrency & Worker Safety
1. **Claim-Before-Dispatch (`TX1`)**: `WebhookDeliveryJpaRepository.claimDueById` executes `SELECT ... FOR UPDATE SKIP LOCKED` with `status IN ('PENDING', 'RETRY_SCHEDULED') AND (next_retry_at IS NULL OR next_retry_at <= :now)`. Marks `PROCESSING`, increments `attempt_count`, sets `lease_expires_at = now + 2m`, decrypts pinned secret, computes HMAC signature, and commits **before** any outbound HTTP call starts.
2. **Stale Lease Recovery**: `WebhookDeliveryScheduler` runs `findStaleProcessingIds(now, batchSize)` for rows stuck in `PROCESSING` past `lease_expires_at` (e.g. pod crash mid-HTTP call) and reclaims via `reclaimStaleLease()` into `RETRY_SCHEDULED` (`TIMEOUT`, `next_retry_at = now`).
3. **Completion (`TX2`)**: Persists updated `webhook_deliveries` state, endpoint `last_succeeded_at` / `last_failed_at`, and appends an immutable `webhook_delivery_attempts` row recording `attempt_number`, `trigger_type`, `secret_version_used`, `signed_timestamp`, `signature_header`, `http_status`, `duration_ms`, bounded `response_excerpt`, `failure_category`, and `retry_decision`.
