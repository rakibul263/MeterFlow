# Security and Reliability Engineering

This document describes the authentication, authorization, multi-tenancy isolation, cryptographic controls, SSRF mitigation, failure recovery mechanisms, and observability implemented in MeterFlow.

> [!NOTE]
> **Verification Boundary:** Security controls summarized here are verified through automated unit/slice tests (`AuthAndSecuritySliceTest`, `WebhookDomainAndSsrfSecurityTest`, `Phase12UiSecurityAndControllerTest`) and Spring Integration tests (`ProdSecurityProfileIT`, `Phase2IdentityAndTenantIT`..`Phase12UiAndReportingIT`). **No formal external penetration test or compliance audit (SOC 2 / PCI-DSS) has been conducted.**

---

## 1. Dual-Channel Authentication & CSRF Architecture

Implemented in [`SecurityConfig`](../../src/main/java/com/meterflow/shared/security/SecurityConfig.java):
- **REST API Channel (`/api/v1/**`):** Stateless JWT Bearer token validation via `JwtAuthenticationFilter` (`AccessTokenAuthenticator`). Unauthenticated API calls receive RFC 9457 `401 Unauthorized` JSON (`RestAuthenticationEntryPoint`); unauthorized actions receive `403 Forbidden` JSON (`RestAccessDeniedHandler`).
- **Browser Portal Channel (`/admin/**`, `/portal/**`, `/login`, `/register`):** Stateful servlet session cookie `METERFLOW_SESSION` (`HttpOnly = true`, `SameSite = Lax`) protected by Spring Security 7 CSRF tokens across all form submissions, redirecting invalid/unauthenticated requests cleanly to `/login`, `/unauthorized`, `/forbidden`, or `/session-expired`.
- **Password & Token Hygiene:** Passwords use BCrypt (`PasswordPolicyValidator`); refresh tokens rotate on use as SHA-256 hashes (`refresh_tokens`), with `TokenFamilyRevocationService` invalidating entire token families if a rotated token is replayed. Auth endpoints throttle abuse via `AuthRateLimiter`.

---

## 2. Role-Based Access Control (RBAC) & Tenant Isolation

- **Organization Role Hierarchy (`OrganizationRole`):** `OWNER`, `ADMIN`, `BILLING_ADMIN`, `FINANCE`, `DEVELOPER`, `VIEWER`, evaluated by [`OrganizationPermissionPolicy`](../../src/main/java/com/meterflow/customer/api/OrganizationPermissionPolicy.java). Platform operators hold separate `PlatformRole` privileges without conflating global operator rights into tenant roles.
- **Anti-IDOR Enforcement:** Services never trust client-supplied `organizationId` payloads or query parameters without verifying membership via [`CurrentActorAccessor`](../../src/main/java/com/meterflow/shared/api/CurrentActorAccessor.java) and [`OrganizationAccessApi`](../../src/main/java/com/meterflow/customer/api/OrganizationAccessApi.java).
- **Secrets Management:**
  - `.env` is ignored; only `.env.example` placeholder keys exist in version control.
  - Production profile (`application-prod.yml`) enforces externalized secrets (`METERFLOW_JWT_SECRET`, `METERFLOW_WEBHOOK_ENCRYPTION_KEY`, `SPRING_DATASOURCE_PASSWORD`, `REDIS_PASSWORD`) and disables Swagger UI (`springdoc.swagger-ui.enabled=false`) and open CORS wildcards.
  - Webhook secrets are encrypted at rest with AES-256-GCM (`AesGcmSecretEncryptor`) and never returned in read endpoints.

---

## 3. Webhook Delivery & SSRF / DNS-Rebinding Protection (`Phase 11`)

- **Registration & Runtime Guards ([`WebhookUrlValidator`](../../src/main/java/com/meterflow/webhook/domain/WebhookUrlValidator.java), [`JdkWebhookDnsResolver`](../../src/main/java/com/meterflow/webhook/infrastructure/JdkWebhookDnsResolver.java)):**
  - Non-local profiles require HTTPS endpoints; private, loopback, link-local, and multicast IPs are blocked.
  - DNS resolution re-validates destination IPs immediately prior to outbound HTTP dispatch to mitigate DNS-rebinding TOCTOU attacks.
  - Redirects are restricted, HTTP connect/read timeouts are enforced, and response capture sizes are capped.
- **Payload Integrity:** Deliveries include `X-MeterFlow-Signature: t=<epoch>,v1=<HMAC-SHA256>` computed by `WebhookHmacSigner`.

---

## 4. Failure Recovery, Idempotency & Observability (`C4`)

| Failure Scenario | Implemented Recovery Mechanism | Durable Source of Truth |
|---|---|---|
| **Ingestion HTTP timeout / retry** | `ON CONFLICT (organization_id, idempotency_key) DO NOTHING` + SHA-256 `payload_hash` comparison (`DUPLICATE_IGNORED` vs `IDEMPOTENCY_CONFLICT`) | `usage_events` (`V3`) |
| **Worker crash after ingestion** | Outbox relay `UsageOutboxScheduler` locks unclaimed rows via `FOR UPDATE SKIP LOCKED`; unique event tracking prevents double-aggregation | `outbox_events` (`V3`), `usage_aggregations` (`V4`) |
| **Spring Batch Billing crash at customer N** | Restarting `BillingRun` skips `SUCCEEDED` `billing_run_items` and reuses Spring Batch `BATCH_*` chunk checkpoints; `uq_invoice_active_sub_period` blocks duplicate invoices | `BATCH_*`, `billing_run_items`, `invoices` (`V7`) |
| **Redis restart or eviction during Live Spend** | `LiveSpendCalculationService` recomputes live estimate directly from PostgreSQL `usage_aggregations`; `uq_bta_dedup` prevents duplicate 50/80/100% alerts | `spend_estimates`, `budget_threshold_alerts` (`V9`) |
| **Payment gateway timeout / decline** | `MockPaymentProvider` attempt logged immutably; automatic Day `1/3/7` retries via `DunningRetryScheduler`; subscription suspension/reactivation atomically tracked | `payment_attempts`, `dunning_records`, `payment_retries` (`V10`) |
| **Webhook receiver offline (`5xx` / timeout)** | 7-step exponential backoff (`60s` to `86400s`) persisted in DB; manual replay appends `webhook_delivery_attempts` on existing delivery | `webhook_deliveries`, `webhook_delivery_attempts` (`V11`) |

- **Observability (`C4`):** Spring Actuator exposes `/actuator/health/liveness`, `/actuator/health/readiness`, `/actuator/info`, and `/actuator/prometheus`; `CorrelationIdFilter` propagates `X-Correlation-Id` into structured logs and `audit_logs`.
