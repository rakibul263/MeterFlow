# Security Architecture

This document defines MeterFlow's security architecture across authentication, authorization, multi-tenant customer data isolation, transport/storage hygiene, and anti-abuse controls. No security code is implemented in Phase 0; this blueprint governs Phases 1–14.

---

## 1. Authentication Architecture (Dual-Channel)

MeterFlow serves two distinct client categories:
1. **Human Interactive Users (Admin, Billing Operator, Customer Portal)**:
   - **REST API Clients / SPA**: Stateless JWT (`Authorization: Bearer <token>`) signed via HMAC-SHA256 / RSA key (`METERFLOW_JWT_SECRET`) with short access token TTL (`15 minutes`) and rotatable refresh tokens (hashed at rest).
   - **Thymeleaf Web UI (Phase 12)**: Stateful server-side Spring Security HTTP sessions backed by Redis (or in-memory/Redis session store) using `HttpOnly`, `SameSite=Lax`, `Secure` (when HTTPS) cookies + **synchronizer CSRF tokens**.
2. **Machine-to-Machine Usage Producers (External Applications)**:
   - Scoped **API Keys** passed via `X-API-Key: mf_live_<prefix>_<secret>`.
   - Only the **key prefix** (for O(1) lookup) and a **SHA-256 / Argon2id hash** of the full key are persisted in `api_keys`; raw secrets are shown **once** at creation and never stored or logged.
   - API keys carry explicit scopes (`usage:write`, `live-spend:read`) and optional `customer_id` binding so compromised tenant ingestion keys cannot query admin endpoints or emit events for other customers.

---

## 2. Password Hashing & Credential Hygiene
- User passwords in `users.password_hash` use **`BCryptPasswordEncoder(strength = 12)`** (or `Argon2PasswordEncoder` — standard Spring Security `DelegatingPasswordEncoder` defaulting to `bcrypt` or `argon2`).
- Password minimum policy: `>= 12` characters; enforced via Bean Validation on registration/password change.
- Secrets (`METERFLOW_JWT_SECRET`, `METERFLOW_CRYPTO_KEY`, DB/Redis credentials) are injected solely via environment variables; missing secrets fail startup validation (C2).
- Logs mask all `Authorization`, `X-API-Key`, and `X-MeterFlow-Signature` headers and suppress request bodies containing credentials.

---

## 3. Role-Based Access Control (RBAC)
Four core roles (`RoleName`):
- `SUPER_ADMIN`: Full platform authority, user & role governance, security configuration, system diagnostics.
- `ADMIN`: Customer, metric, pricing plan/version management, tax rules, simulation, reporting, operational administration (no super-admin privilege escalation).
- `BILLING_OPERATOR`: Trigger/restart billing runs, issue credit notes & dispute adjustments, inspect/replay webhooks, oversee dunning & manual payment resolution. Cannot alter pricing plan rules or system roles.
- `CUSTOMER`: Self-service portal access strictly scoped to their linked `customer_id` (view own live spend, usage, budgets, invoices, explanations, credit balance, pay own invoices, manage own webhook endpoints).

Full endpoint mappings are defined in [Role-Permission Matrix](../security/role-permission-matrix.md).

---

## 4. Customer-Level Data Isolation (IDOR Prevention)
Preventing Customer A from reading or mutating Customer B's data is enforced through **defense-in-depth across three layers**:
1. **Authentication Principal Binding**: When a `CUSTOMER` authenticates, `MeterFlowPrincipal` populates `authenticatedCustomerId` directly from the trusted `customer_users` (or `api_keys`) database mapping — **never** from client headers (`X-Customer-Id`) or query strings.
2. **Application Service Guard (`TenantAuthorizationGuard`)**: Every customer-scoped service method verifies:
   - If `actor.hasAnyRole(SUPER_ADMIN, ADMIN, BILLING_OPERATOR)` -> permitted per RBAC.
   - If `actor.isCustomer()` -> `Objects.equals(requestedCustomerId, actor.customerId())` MUST hold; otherwise throws `AccessDeniedException` -> `403 Forbidden` (or `404 Not Found` on nested resource lookup by foreign `invoiceId` / `subscriptionId` / `webhookId` to avoid leaking existence!).
3. **Database Query Scoping**: Repository methods accept `customerId` explicitly (`findByIdAndCustomerId(invoiceId, actor.customerId())`) when invoked by customer-scoped contexts so even a missing service guard cannot leak cross-tenant rows.

---

## 5. CSRF, CORS, Input Validation & Rate Limiting
- **CSRF**:
  - **Enabled** for browser session routes (`/ui/**`, `/login`, `/logout`).
  - **Disabled specifically** for stateless Bearer JWT / `X-API-Key` endpoints (`/api/v1/**`) where browser ambient cookies are not used for authentication.
- **CORS**: Explicit allowlist via `METERFLOW_CORS_ALLOWED_ORIGINS` (no wildcard `*` with `allowCredentials=true`).
- **Input Validation**: Jakarta Bean Validation (`@Valid`, `@NotNull`, `@Size(max=1000)`, `@DecimalMin("0")`) on every request DTO; strict Jackson configuration rejecting unknown properties where appropriate on financial/config payloads (`FAIL_ON_UNKNOWN_PROPERTIES`) and preventing JSON depth bombs.
- **SQL Injection Prevention**: Exclusive use of parameterized JPA/JPQL and `JdbcTemplate` / `JdbcClient` bind variables — zero string concatenation in SQL, even for dynamic metric filters (which evaluate in Java memory against parsed properties, never dynamically interpolated SQL!).
- **Rate Limiting**:
  - Redis token-bucket / sliding-window rate limiter on `POST /api/v1/auth/login` (brute-force protection, e.g., 10 req/min/IP) and per-API-key / per-IP quotas on `POST /api/v1/usage-events/batch` (returning `429 Too Many Requests` + `Retry-After` header under abusive bursts, tuned above QA2's `2,000 EPS` legitimate load test target).

---

## 6. Webhook Security & Secret Storage
- **Endpoint URL Validation (SSRF Mitigation)**: `WebhookEndpoint` registration rejects non-HTTPS URLs in production profiles and blocks private/loopback/link-local/metadata IP ranges (`127.0.0.0/8`, `10.0.0.0/8`, `169.254.169.254/32`, `::1`, etc.) before saving AND before dispatching outbound HTTP calls.
- **Signing Secret Encryption at Rest**: `webhook_endpoints.signing_secret_encrypted` uses **AES-256-GCM** with a random 96-bit IV per row keyed by `METERFLOW_CRYPTO_KEY`.
- **HMAC-SHA256 Signing & Replay Protection**: Header `X-MeterFlow-Signature: t=<unix_epoch_seconds>,v1=<hex(hmac_sha256(secret, t + "." + rawBody))>`. Consumers reject timestamps outside a `+-300s` tolerance window to defeat replay attacks.

---

## 7. High-Risk Endpoints & Immutable Audit Logging
- **High-Risk Endpoints**:
  - `POST /api/v1/auth/login`, `POST /api/v1/api-keys` (credential minting)
  - `POST /api/v1/billing-runs`, `POST /api/v1/invoices/{id}/finalize` (financial state transitions)
  - `POST /api/v1/invoices/{id}/credit-notes`, `POST /api/v1/customers/{id}/credits` (direct monetary balance changes)
  - `POST /api/v1/pricing-plans/{id}/versions/{v}/publish` (locks immutable pricing definitions)
  - `POST /api/v1/webhooks/endpoints`, `POST /api/v1/webhooks/deliveries/{id}/replay` (SSRF & outbound trigger risk)
- **Immutable Audit Trail (`audit_logs`)**: Every security-sensitive or financial mutation writes an append-only `audit_logs` record capturing `actor_user_id`, `actor_role`, `customer_id`, `action`, `entity_type`, `entity_id`, `before_state`, `after_state`, `ip_address`, `correlation_id`, and `created_at` UTC.
