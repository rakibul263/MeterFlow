# MeterFlow — Phase 10 Security and Tenant Isolation

## 1. Tenant Authorization & IDOR Prevention

- Resolved exclusively on the server via [PaymentOrganizationContextResolver.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/application/PaymentOrganizationContextResolver.java) using authenticated `CurrentActorAccessor` + `OrganizationAccessApi`:
  - Read endpoints (`GET /api/v1/payments`, `GET /api/v1/payments/{id}`, `GET /api/v1/payments/invoices/{id}/summary`, `GET /api/v1/dunning/**`, `GET /api/v1/customers/{customerId}/payment-account`) require `OrganizationPermission.ORG_READ`.
  - Financial mutation endpoints (`POST /pay`, `POST /resolve-review`, `POST /write-off`, `POST /hold`, `POST /release-hold`, `POST /run-due-retries`) require `OrganizationPermission.BILLING_MANAGE` (`OWNER`, `BILLING_ADMIN`).
- Every payment, attempt, dunning record, retry, and account query scopes all SQL lookups strictly by `organization_id` (preventing cross-tenant IDOR access even when UUIDs are known).

## 2. Customer Self-Approval Prevention & Mock Provider Controls

- [InitiatePaymentRequest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/api/InitiatePaymentRequest.java) provides **no** outcome-forcing parameter.
- [PlatformMockPaymentController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/api/PlatformMockPaymentController.java) (`/api/v1/platform/payments/mock-scenarios`) enforces `@PreAuthorize("hasRole('PLATFORM_ADMIN')")` AND is disabled by default (`meterflow.payments.mock.simulation-endpoint-enabled: false` in `application.yml`). Ordinary tenant users (`PlatformRole.USER`) receive HTTP `403 ACCESS_DENIED`.

## 3. Secret & Token Protection

- [TokenSanitizer.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/domain/TokenSanitizer.java) masks payment method tokens (`tok_****5678`) before storing `payment_method_token_masked` and redacts sensitive keys (`cardNumber`, `cvv`, `secret`, `password`, `token`) from `provider_metadata` JSONB and logs.

## 4. RFC 9457 Problem Details Error Mapping

`PaymentErrorCode` maps domain failures deterministically (`INVOICE_NOT_FOUND` -> `404`, `PAYMENT_ALREADY_IN_FLIGHT` / `INVOICE_ALREADY_SETTLED` / `INVOICE_NOT_PAYABLE` / `REACTIVATION_BLOCKED` / `IDEMPOTENCY_CONFLICT` -> `409`, `CURRENCY_MISMATCH` / `PAYMENT_EXCEEDS_OUTSTANDING_BALANCE` / `INVALID_PAYMENT_AMOUNT` -> `422`, `PLATFORM_ADMIN_REQUIRED` -> `403`).
