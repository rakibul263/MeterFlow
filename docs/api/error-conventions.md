# API Error Conventions (RFC 9457 Problem Details)

MeterFlow standardizes every non-2xx API error response using **RFC 9457 Problem Details for HTTP APIs** (`Content-Type: application/problem+json`).

---

## 1. Standard Response Structure

Every error response includes the five standard RFC 9457 members plus MeterFlow's diagnostic extension members (`errorCode`, `timestamp`, `correlationId`, and optional `errors` or `context`):

| Field | Type | Presence | Description |
|---|---|---|---|
| `type` | URI String | Always | Stable URI identifying the problem class (`https://meterflow.dev/errors/<kebab-code>`). |
| `title` | String | Always | Human-readable summary constant for the `type`. |
| `status` | Integer | Always | HTTP status code matching the transport status. |
| `detail` | String | Always | Actionable explanation specific to this request occurrence (never leaks stack traces or SQL internals). |
| `instance` | URI String | Always | Request path that produced the error (e.g., `/api/v1/subscriptions/0193a...`). |
| `errorCode` | String | Always | Stable machine-readable upper-snake-case enum string for client branching. |
| `timestamp` | ISO-8601 UTC | Always | Server UTC timestamp when the error occurred. |
| `correlationId` | String | Always | Distributed trace / correlation ID matching structured JSON logs. |
| `errors` | Array | Conditional | Present on `400` / `422` Bean Validation errors: `[{ "field", "code", "message", "rejectedValue" }]`. |

---

## 2. Canonical HTTP Status & Error Code Mapping

| HTTP Status | `errorCode` | Trigger Scenario |
|---|---|---|
| `400 Bad Request` | `MALFORMED_REQUEST_BODY` | Invalid JSON syntax, invalid UUID/ISO date format, missing required header (`Idempotency-Key` where required). |
| `400 Bad Request` | `VALIDATION_FAILED` | Jakarta Bean Validation violation (`@NotBlank`, `@Positive`, batch size `< 1` or `> 1000`). |
| `401 Unauthorized` | `AUTHENTICATION_REQUIRED` | Missing, expired, malformed, or revoked JWT / `X-API-Key` / session cookie. |
| `403 Forbidden` | `ACCESS_DENIED` | Valid identity lacks required RBAC role or `CUSTOMER` attempts cross-tenant access to another `customerId`. |
| `404 Not Found` | `RESOURCE_NOT_FOUND` | Requested entity does not exist (or cross-tenant nested resource hidden to avoid existence leakage). |
| `409 Conflict` | `IDEMPOTENCY_CONFLICT` | Reused `idempotencyKey` with a different canonical SHA-256 payload hash. |
| `409 Conflict` | `PLAN_VERSION_IMMUTABLE` | Attempt to mutate/delete a `PUBLISHED` or `DEPRECATED` `PricingPlanVersion`. |
| `409 Conflict` | `INVALID_STATE_TRANSITION` | Illegal subscription, invoice, or billing run lifecycle transition (e.g., editing a `FINALIZED` invoice). |
| `409 Conflict` | `CONCURRENT_MODIFICATION` | Optimistic lock (`@Version`) mismatch after concurrent update. |
| `422 Unprocessable Entity` | `CURRENCY_MISMATCH` | Cross-currency subscription, plan migration, credit, or invoice operation (`BDT` vs `USD`). |
| `422 Unprocessable Entity` | `INSUFFICIENT_CREDIT_BALANCE` | Requested debit or credit note exceeds permissible balance / invoice ceiling. |
| `422 Unprocessable Entity` | `INVALID_PRICING_CONFIGURATION` | Overlapping/gapped pricing tiers or unregistered custom `chargeType` key. |
| `422 Unprocessable Entity` | `UNSAFE_WEBHOOK_URL` | Webhook URL fails HTTPS or SSRF private-IP restriction. |
| `429 Too Many Requests` | `RATE_LIMIT_EXCEEDED` | Auth brute-force or ingestion burst limit exceeded (includes `Retry-After` header). |
| `500 Internal Server Error` | `INTERNAL_SERVER_ERROR` | Unhandled server exception (opaque detail; full stack logged internally with `correlationId`). |

---

## 3. Example RFC 9457 Error Payloads

### Validation Error (`400 Bad Request`)
```json
{
  "type": "https://meterflow.dev/errors/validation-failed",
  "title": "Request validation failed",
  "status": 400,
  "detail": "One or more request fields failed validation constraints.",
  "instance": "/api/v1/usage-events/batch",
  "errorCode": "VALIDATION_FAILED",
  "timestamp": "2026-12-08T05:30:12.412Z",
  "correlationId": "019446e0-92b1-7f10-8a11-3c987112aa01",
  "errors": [
    {
      "field": "events",
      "code": "Size",
      "message": "Batch size must be between 1 and 1000 events",
      "rejectedValue": 1250
    }
  ]
}
```

### Financial State Conflict (`409 Conflict`)
```json
{
  "type": "https://meterflow.dev/errors/invalid-state-transition",
  "title": "Invalid lifecycle state transition",
  "status": 409,
  "detail": "Finalized invoice INV-202612-000142 is immutable and cannot be modified. Issue a credit note or adjustment instead.",
  "instance": "/api/v1/invoices/019446e1-1122-7c00-9901-8812aa001122/finalize",
  "errorCode": "INVALID_STATE_TRANSITION",
  "timestamp": "2026-12-08T05:31:00.004Z",
  "correlationId": "019446e1-1122-7c00-9901-8812aa001123"
}
```
