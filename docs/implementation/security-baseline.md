# Phase 1 Security Baseline

This document records MeterFlow's initial secure-by-default Spring Security configuration established in Phase 1 prior to Phase 2 authentication/RBAC implementation.

---

## 1. Security Filter Chain Configuration (`SecurityConfig`)
- **Session Management**: `SessionCreationPolicy.STATELESS` (stateless REST API baseline).
- **CSRF**: Disabled for stateless API baseline (`AbstractHttpConfigurer::disable`); browser UI CSRF protection will be configured separately in Phase 12 under `/ui/**`.
- **Default Auth Flows Disabled**: Default Spring `formLogin` and `httpBasic` are disabled to avoid browser basic-auth prompts or unintended default login pages.
- **CORS**: Explicit origin allowlist injected from `MeterFlowSecurityProperties.allowedCorsOrigins()` (`allowedMethods: GET, POST, PUT, PATCH, DELETE, OPTIONS`). In `prod`, `METERFLOW_CORS_ALLOWED_ORIGINS` is mandatory and startup fails fast if omitted.
- **Exception Translation**: `RestAuthenticationEntryPoint` (`401`) and `RestAccessDeniedHandler` (`403`) delegate to `HandlerExceptionResolver` -> `GlobalExceptionHandler`, guaranteeing uniform RFC 9457 `application/problem+json` error responses without leaking internals.

## 2. Endpoint Access Policy

| Endpoint Pattern | `local` / `dev` / `test` Access | `prod` Access | Notes |
|---|---|---|---|
| `/actuator/health`, `/actuator/health/**` | `permitAll()` | `permitAll()` | Liveness and readiness probes (`prod` sets `show-details: when-authorized`) |
| `/v3/api-docs/**`, `/swagger-ui/**`, `/swagger-ui.html` | `permitAll()` (when `swagger-enabled=true`) | **`authenticated()` (disabled via `springdoc.*.enabled=false` + `swagger-enabled=false`)** | Zero public OpenAPI schema leakage in production |
| `/actuator/**` (non-health, e.g. `/prometheus`, `/metrics`, `/info`) | `authenticated()` | `authenticated()` | Prevents unauthenticated metric/environment scraping |
| `/**` (including `/api/v1/**`) | `authenticated()` | `authenticated()` | Secure-by-default deny until Phase 2 auth is added |

## 3. Development Behavior & Known Limitations Before Phase 2
- **No Hardcoded Credentials**: No default in-memory user or hardcoded dev password exists in `src/main`.
- **No Auth Issuance Yet**: JWT issuance, refresh tokens, `X-API-Key` validation, user login/registration, and `CUSTOMER` tenant isolation (`IDOR` guards) are intentionally out of scope for Phase 1 and will be implemented in **Phase 2 (`identity` and `customer` modules)**.
- **Test Verification**: Protected paths and Actuator security are verified via `MockMvc` (`@WithMockUser` and unauthenticated `401` assertions) in `GlobalExceptionHandlerTest`, `MeterFlowInfrastructureIT`, and `ProdSecurityProfileIT`.
