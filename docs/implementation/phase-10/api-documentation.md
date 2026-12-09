# MeterFlow — Phase 10 REST API Documentation

All endpoints require Bearer JWT authentication, resolve tenant scope via server-side membership (`X-Organization-Id` optional when single active organization), and emit RFC 9457 Problem Details on errors.

## 1. Payments API ([PaymentController](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/api/PaymentController.java))

| Method & Path | Permission | Purpose | Response Codes |
|---|---|---|---|
| `POST /api/v1/payments/invoices/{invoiceId}/pay` | `BILLING_MANAGE` | Initiate full or optional partial payment (`Idempotency-Key` supported) | `201 Created` (new), `200 OK` (idempotent replay), `400`, `403`, `404`, `409`, `422` |
| `GET /api/v1/payments` | `ORG_READ` | List organization payments (`customerId`, `invoiceId`, `status`, `page`, `size <= 100`) | `200 OK` (`PagedResponse<PaymentResponse>`) |
| `GET /api/v1/payments/{paymentId}` | `ORG_READ` | Retrieve payment details and `attempts[]` history | `200 OK`, `403`, `404` |
| `GET /api/v1/payments/invoices/{invoiceId}/summary` | `ORG_READ` | Retrieve invoice payable balance (`grandTotal`, credits, paid, outstanding), `payments[]`, and `activeDunning` | `200 OK`, `403`, `404` |
| `POST /api/v1/payments/{paymentId}/resolve-review` | `BILLING_MANAGE` | Resolve `REQUIRES_REVIEW` timeout payment (`approveSuccess`, `providerReference`, `reason`) | `200 OK`, `403`, `404`, `409` |

## 2. Dunning & Customer Payment Standing API ([DunningController](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/api/DunningController.java))

| Method & Path | Permission | Purpose | Response Codes |
|---|---|---|---|
| `GET /api/v1/dunning` | `ORG_READ` | List dunning records (`customerId`, `invoiceId`, `state`, `page`, `size <= 100`) | `200 OK` (`PagedResponse<DunningRecordResponse>`) |
| `GET /api/v1/dunning/{dunningId}` | `ORG_READ` | Inspect dunning state, Day 1/3/7 `retries[]`, and `history[]` | `200 OK`, `403`, `404` |
| `POST /api/v1/dunning/{dunningId}/write-off` | `BILLING_MANAGE` | Write off uncollectible dunning and reconcile standing | `200 OK`, `403`, `404`, `409` |
| `POST /api/v1/dunning/run-due-retries` | `BILLING_MANAGE` | Trigger bounded execution of due `SCHEDULED` retries for active org | `200 OK` (`DunningBatchResultResponse`) |
| `GET /api/v1/customers/{customerId}/payment-account` | `ORG_READ` | Inspect customer payment standing (`ACTIVE`, `PAST_DUE`, `SUSPENDED`) & history | `200 OK` |
| `POST /api/v1/customers/{customerId}/payment-account/hold` | `BILLING_MANAGE` | Place administrative suspension hold | `200 OK`, `400`, `403` |
| `POST /api/v1/customers/{customerId}/payment-account/release-hold` | `BILLING_MANAGE` | Release administrative hold (blocked if unresolved dunning remains) | `200 OK`, `403`, `409` |

## 3. Platform Admin Mock Simulation API ([PlatformMockPaymentController](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/api/PlatformMockPaymentController.java))

| Method & Path | Access Control | Purpose |
|---|---|---|
| `POST /api/v1/platform/payments/mock-scenarios` | `PLATFORM_ADMIN` + `simulation-endpoint-enabled=true` | Register deterministic mock scenario rule |
| `GET /api/v1/platform/payments/mock-scenarios` | `PLATFORM_ADMIN` + opt-in property | List active scenario rules |
| `DELETE /api/v1/platform/payments/mock-scenarios/{ruleId}` | `PLATFORM_ADMIN` + opt-in property | Remove single rule |
| `DELETE /api/v1/platform/payments/mock-scenarios` | `PLATFORM_ADMIN` + opt-in property | Reset scenario registry and provider idempotency cache |
