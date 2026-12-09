# Phase 11 — Webhook Architecture

## Module Boundary (`com.meterflow.webhook`)
Implemented within the dedicated `webhook` Spring Modulith module ([package-info.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/webhook/package-info.java)):
- **Allowed Dependencies**: `shared::api`, `shared::domain`, `shared::exception`, `customer::api`, `invoicing::api`, `payments::api`, `livespend::api`.
- **Forbidden Dependencies**: `catalogue`, `metering`, `subscription`, `credits`, `identity`, `notification`, `simulation`, `reporting` (enforced by [ArchitectureRulesTest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/ArchitectureRulesTest.java) and [ModularityTests.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/ModularityTests.java)).

## Split-Transaction Architecture (Zero Locks Held During HTTP I/O)

```mermaid
flowchart LR
    EVT["Domain Events (invoicing / payments / livespend)"] --> ING["WebhookEventIngestionService"]
    ING -->|"ON CONFLICT DO NOTHING"| DB1["webhook_events & webhook_deliveries"]
    SCH["WebhookDeliveryScheduler"] --> CLAIM["TX1 Claim SKIP LOCKED (PROCESSING + Lease)"]
    CLAIM --> HTTP["WebhookHttpDispatcher (JIT SSRF + HMAC-SHA256)"]
    HTTP --> RES["TX2 CompleteAttempt (SUCCEEDED / RETRY_SCHEDULED / FAILED_PERMANENTLY)"]
```

| Layer | Key Classes | Responsibility |
|---|---|---|
| API | `WebhookEndpointController`, `WebhookDeliveryController`, `WebhookQueryApi` | Tenant-scoped REST CRUD, dispatch trigger, manual replay |
| Domain | `WebhookUrlValidator`, `WebhookHmacSigner`, `WebhookRetryPolicy`, `WebhookDeliveryStateMachine` | Pure SSRF/IP rules, raw-body MAC, 7-step backoff, transitions |
| Application | `WebhookEndpointService`, `WebhookEventIngestionService`, `WebhookDeliveryTransactionHelper`, `SingleWebhookDeliveryExecutor`, `WebhookDeliveryService`, `WebhookDeliveryScheduler` | Secret lifecycle, fan-out, short-TX split execution |
| Infrastructure | `AesGcmSecretEncryptor`, `JdkWebhookDnsResolver`, `WebhookHttpDispatcher`, `JdbcWebhookInsertHelper` | AES-256-GCM at rest, `HttpClient.Redirect.NEVER`, idempotent inserts |

## Design & Architectural Decisions
- Connected `livespend::api` (`BudgetThresholdReachedEvent`) directly to `webhook` rather than duplicating threshold events inside `invoicing::api`, keeping the 14-module DAG strictly acyclic.
- Outbound dispatch NEVER wraps external HTTP calls inside `@Transactional`; database locks release immediately after setting `status = 'PROCESSING'` and `lease_expires_at`.
