# Phase 11 — Webhook Event Contracts

## Supported Event Types (`WebhookEventType`)
`WebhookEventTypeConverter` persists exact lowercase wire strings matching PostgreSQL `CHECK` constraints in [V11__init_webhooks_and_simulation.sql](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/db/migration/V11__init_webhooks_and_simulation.sql):

| Enum Value | Canonical Wire Name | Source Domain Event | Trigger Module |
|---|---|---|---|
| `INVOICE_FINALISED` | `invoice.finalised` | `InvoiceFinalizedEvent` | `invoicing::api` |
| `PAYMENT_FAILED` | `payment.failed` | `PaymentFailedEvent` | `payments::api` |
| `USAGE_THRESHOLD_REACHED` | `usage.threshold_reached` | `BudgetThresholdReachedEvent` | `livespend::api` |

## Canonical Versioned Payload Envelope (`apiVersion = "2026-01"`)
Every persisted `webhook_events.raw_payload` stores the exact immutable UTF-8 JSON bytes reused identically across initial delivery, retries, and manual replays:

### 1. `invoice.finalised`
```json
{
  "eventId": "0194b1e0-1234-7000-8000-000000000101",
  "eventType": "invoice.finalised",
  "apiVersion": "2026-01",
  "occurredAt": "2026-10-05T11:33:20Z",
  "organizationId": "0194b1e0-0000-7000-8000-000000000001",
  "resourceId": "0194b1e0-5555-7000-8000-000000000501",
  "data": {
    "invoiceId": "0194b1e0-5555-7000-8000-000000000501",
    "invoiceNumber": "INV-2026-0001",
    "customerId": "0194b1e0-3333-7000-8000-000000000301",
    "currency": "USD",
    "subtotalAmount": "150.0000",
    "taxTotalAmount": "22.5000",
    "grandTotalAmount": "172.5000",
    "issueDate": "2026-10-01T00:00:00Z",
    "dueDate": "2026-10-15T00:00:00Z",
    "finalizedAt": "2026-10-05T11:33:20Z"
  }
}
```

### 2. `payment.failed`
Fields in `data`: `paymentId`, `attemptId`, `customerId`, `invoiceId`, optional `subscriptionId`, `amountAttempted`, `currency`, `attemptNumber`, optional `retryDayOffset`, `failureCode`, `failureReason`, `failedAt`.

### 3. `usage.threshold_reached`
Fields in `data`: `alertId`, `budgetId`, `budgetName`, `scope`, `customerId`, optional `subscriptionId`, optional `metricId`, `billingPeriodKey`, `periodStart`, `periodEnd`, `thresholdPercent` (`50`/`80`/`100`), `consumedAmount`, `budgetAmount`, `consumptionPercentage`, `currency`, `triggeredAt`.

## Idempotent Persistence & Fan-Out Guards
- `webhook_events`: `UNIQUE (organization_id, source_event_id, event_type)` via `JdbcWebhookInsertHelper.tryInsertWebhookEvent`.
- `webhook_deliveries`: `UNIQUE (webhook_event_id, webhook_endpoint_id)` via `JdbcWebhookInsertHelper.tryInsertWebhookDelivery`.
- Endpoint fan-out filters `active = TRUE`, matching `event_type`, and `(customer_id IS NULL OR customer_id = :customerId)`, pinning the active secret ID at fan-out time. No PII credentials, tokens, or secrets appear in any payload.
