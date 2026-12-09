# Security Review — Phase 2 (Identity & Customer Management)

**Review Scope**: All code implemented under `com.meterflow.shared`, `com.meterflow.identity`, `com.meterflow.customer`, database migration `V2__init_identity_and_customer.sql`, and Spring profile configurations.

## 1. Security Checklist Verification

| # | Security Control | Status | Implementation Evidence |
|---|---|---|---|
| 1 | Adaptive password hashing (BCrypt) | **PASS** | `IdentitySecurityConfig` constructs `BCryptPasswordEncoder` with validated work factor `10–14` (`MeterFlowAuthProperties`; `12` in `application-local.yml` and `application-prod.yml`). |
| 2 | Password non-disclosure | **PASS** | `passwordHash` excluded from `UserSummary`, `UserProfileResponse`, exception messages, and `audit_logs`. |
| 3 | Password complexity & weak-password checks | **PASS** | `PasswordPolicyValidator` enforces `12–128` chars, `>= 4` distinct chars, rejects `COMMON_WEAK_PASSWORDS`, and rejects email local-part substrings. |
| 4 | Signing secrets externalized (prod fail-closed) | **PASS** | `application-prod.yml` binds `${METERFLOW_JWT_SECRET}` with no fallback default; `MeterFlowJwtProperties` enforces `@NotBlank` and `@Size(min = 32)`. |
| 5 | Strict JWT claims & signature validation | **PASS** | `JwtTokenService` verifies HS256 (`MacAlgorithm.HS256`), `iss` (`JwtIssuerValidator`), `aud`, `exp > now`, `nbf <= now`, and parses UUID `sub`. `alg=none` and tampered tokens rejected (`IdentityDomainTest`). |
| 6 | Immediate disabled/suspended user rejection | **PASS** | `AuthService.login`, `AuthService.refresh`, and `JwtTokenService.authenticateBearerToken` all check `UserAccount::isActive` against PostgreSQL. |
| 7 | Non-enumeration & login timing parity | **PASS** | `AuthService.login` returns generic `INVALID_CREDENTIALS` (`401`) for unknown email, wrong password, or suspended user, and runs `passwordEncoder.matches(..., dummyPasswordHash)` on missing email. |
| 8 | Opaque refresh token hashing | **PASS** | `TokenHasher.generateOpaqueRefreshToken()` uses 32 bytes from `SecureRandom`; `refresh_tokens.token_hash` stores only 64-char SHA-256 hex digest (`UNIQUE`). |
| 9 | Atomic refresh rotation & reuse detection | **PASS** | `RefreshTokenJpaRepository.findForUpdateByTokenHash` acquires `PESSIMISTIC_WRITE`. Reuse invokes `TokenFamilyRevocationService.revokeFamilyOnReuse` (`REQUIRES_NEW`) to commit family revocation + `REFRESH_TOKEN_REUSE_REVOKED` audit row before throwing `401 TOKEN_REUSE_DETECTED`. |
| 10 | Full session revocation on password change & logout | **PASS** | `UserAccountService.changePassword` requires current password verification and calls `revokeAllActiveByUserId(..., "PASSWORD_CHANGED", now)`. `AuthService.logout` marks token revoked (`LOGOUT`). |
| 11 | Fail-closed HTTP security chain | **PASS** | `SecurityConfig` sets stateless sessions, disables HTTP Basic / form login, permits only `POST /api/v1/auth/{register,login,refresh,logout}`, `/actuator/health/**`, and profile-gated OpenAPI, requiring auth for all other routes. |
| 12 | Cross-tenant isolation (`organization_id` scoping) | **PASS** | `OrganizationAuthorizationService.authorize` validates active membership in `organization_memberships`; member endpoints scope queries with `findByIdAndOrganizationId(memberId, organizationId)`. |
| 13 | RBAC escalation & self-modification guards | **PASS** | `OrganizationPermissionPolicy` blocks non-`OWNER` from assigning/changing/removing `OWNER`. `OrganizationMembershipService` rejects self role changes/removals (`SELF_ROLE_MODIFICATION_FORBIDDEN`). |
| 14 | Concurrent final-owner protection | **PASS** | `OrganizationMembershipService.assertNotFinalActiveOwner` acquires `PESSIMISTIC_WRITE` (`findByOrganizationIdAndRoleAndStatusForUpdate`) and throws `409 FINAL_OWNER_PROTECTED` if no other active owner exists. |
| 15 | Platform admin vs tenant separation | **PASS** | Registration hardcodes `PlatformRole.USER`. `PlatformOrganizationController` requires `@PreAuthorize("hasRole('PLATFORM_ADMIN')")`; `PLATFORM_ADMIN` gains no implicit membership on `/api/v1/organizations/**`. |
| 16 | Public auth endpoint rate limiting | **PASS** | `AuthRateLimiter` uses atomic Redis Lua `INCR` + `PEXPIRE` on `register`, `login`, `refresh`, throwing `RateLimitExceededException` (`429` + `Retry-After` header). |
| 17 | Client IP spoofing resistance & production error hiding | **PASS** | Controllers use `httpRequest.getRemoteAddr()` (spoofed `X-Forwarded-For` ignored unless reverse-proxy forwarding is explicitly enabled). `application-prod.yml` sets `include-error-details: false` and `swagger-enabled: false`. |
| 18 | Auditability & optimistic locking | **PASS** | All critical identity and tenant mutations persist `audit_logs` records with `correlation_id`; `@Version` conflicts return `409 CONFLICT` without leaking stack traces. |

---

## 2. Hardening Remediations Applied During Review

1. **Encapsulated Security Configuration (`identity.application`)**: Moved `MeterFlowJwtProperties` and `MeterFlowAuthProperties` out of unexported `shared.config` into `identity.application` to preserve strict Spring Modulith encapsulation.
2. **Login Timing Parity (`AuthService.login`)**: Added dummy BCrypt verification on unknown emails so login latency does not leak account existence.
3. **Partial Profile Update Preservation (`UserAccount.updateProfile`)**: Fixed `PATCH /api/v1/users/me` so omitting `displayName` while changing `firstName`/`lastName` preserves the user's existing custom `displayName`.

---

## 3. Open Operational / Residual Risk Notes

- **Trusting Proxy Headers Behind Load Balancers**: Because controllers read `HttpServletRequest.getRemoteAddr()`, deploying behind a reverse proxy or ingress requires enabling Spring Boot's `server.forward-headers-strategy: FRAMEWORK` (with trusted proxy configuration) so per-IP rate limits apply to client IPs rather than the proxy IP.
- **Rate Limiter Fallback Policy**: `AuthRateLimiter` fails open (logs a warning) if Redis is unavailable so temporary cache restarts do not cause total auth outage; for stricter abuse environments, this can be swapped to fail closed per endpoint.
- **Access Token Expiry Window After Password Rotation**: Password rotation revokes all refresh tokens immediately; existing `15m` access tokens remain valid until `exp` unless an explicit `password_changed_at` claim check is added in a future enhancement.
