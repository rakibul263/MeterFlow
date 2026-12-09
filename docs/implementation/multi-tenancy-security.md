# Multi-Tenancy Security & Isolation Design (Phase 2)

## 1. Core Tenant Isolation Principles

MeterFlow implements **shared-database, shared-schema multi-tenancy with application-layer membership enforcement backed by explicit PostgreSQL relational keys (`organization_id`)**:

1. **Identity-First JWTs (No Tenant-Trust Blindness)**:
   JWT access tokens assert *who* the caller is (`sub`, `email`, `platform_role`), not permanent organization permissions. Even if a user is removed from an organization or demoted seconds after a JWT was minted, the very next request fails live checks against `organization_memberships`.
2. **Server-Side Membership Lookup**:
   `OrganizationAuthorizationService.authorize(organizationId, permission)` resolves `actor.userId()` from `CurrentActorAccessor` and verifies an `ACTIVE` membership row for `(organizationId, actor.userId())` inside `organization_memberships`. Callers cannot inject `organizationId` or `role` claims via JWT or request bodies to bypass membership lookup.
3. **Cross-Tenant IDOR Protection**:
   - Path access to `/api/v1/organizations/{orgBId}` by an actor who only belongs to `orgA` returns HTTP `403 ACCESS_DENIED`.
   - Child resource access such as `/api/v1/organizations/{orgBId}/members/{orgAMemberId}` queries `findByIdAndOrganizationId(memberId, organizationId)`—always scoping child lookups by both entity ID and authorized parent `organizationId`, returning `404 MEMBER_NOT_FOUND` rather than leaking cross-tenant entity data.
4. **Inactive Tenant Lockout**:
   When an organization's status is `SUSPENDED` or `DEACTIVATED`, `OrganizationAuthorizationService.authorize(...)` raises `CustomerException(CustomerErrorCode.ORGANIZATION_INACTIVE)` (`403 Forbidden`), blocking tenant operations even for existing active members while preserving audit trails and platform-admin visibility.

---

## 2. Fail-Closed Platform Admin Boundary

- `PlatformOrganizationController` requires `@PreAuthorize("hasRole('PLATFORM_ADMIN')")`.
- `PLATFORM_ADMIN` actors may list all organizations (`GET /api/v1/platform/organizations`) and suspend/reactivate organizations (`PATCH /api/v1/platform/organizations/{organizationId}/status`).
- A `PLATFORM_ADMIN` does **not** bypass `OrganizationAuthorizationService` on customer-scoped `/api/v1/organizations/{organizationId}/**` routes. Unless the platform administrator also holds an active `OrganizationMembership`, tenant read/write calls return `403 ACCESS_DENIED`.

---

## 3. Shared Cross-Module API (`OrganizationAccessApi`)

Downstream Phase 3+ modules (`metering`, `catalogue`, `subscription`, `invoicing`, `payments`, etc.) never query `customer` tables directly. Instead, `com.meterflow.customer.api.OrganizationAccessApi` provides the single authoritative boundary:

- `requirePermission(UUID organizationId, OrganizationPermission permission)`: Validates authenticated actor, active membership, active organization, and required RBAC permission.
- `requireActiveOrganization(UUID organizationId)`: Validates `ORG_READ` on an active tenant and returns `OrganizationSummary`.
- `isActiveMember(UUID organizationId, UUID userId)`: Non-throwing boolean check.
- `findOrganization(UUID organizationId)`: Safe metadata projection for platform/internal workflows.

---

## 4. Persistent Security Audit Logging

Security-critical and cross-tenant actions are appended immutably to `audit_logs` via `AuditRecorder` (`AuditLogService`):

| Action | Trigger | Propagation | Key Metadata |
|---|---|---|---|
| `USER_REGISTERED` | New account onboarding | `REQUIRED` | `email` (never password) |
| `USER_LOGIN_SUCCESS` | Successful authentication | `REQUIRED` | — |
| `USER_LOGIN_FAILED` | Bad email, bad password, or non-ACTIVE user | `REQUIRES_NEW` (`recordIndependent`) | `reason` (`USER_NOT_FOUND`, `BAD_PASSWORD`, `ACCOUNT_<STATUS>`) |
| `REFRESH_TOKEN_REUSE_REVOKED` | Reuse of already-rotated/revoked refresh token | `REQUIRES_NEW` (`TokenFamilyRevocationService`) | `reason = REUSE_DETECTED` |
| `USER_LOGOUT` | Explicit refresh token revocation | `REQUIRED` | `familyId` |
| `PASSWORD_CHANGED` | Authenticated password rotation | `REQUIRED` | `refreshTokensRevoked = true` |
| `ORGANIZATION_CREATED` | Onboarding or `/organizations` create | `REQUIRED` | `slug` |
| `ORGANIZATION_UPDATED` | Organization profile update | `REQUIRED` | `name` |
| `ORGANIZATION_STATUS_CHANGED` | Platform admin status transition | `REQUIRED` | `fromStatus`, `toStatus` |
| `MEMBER_ADDED` | New/reactivated membership | `REQUIRED` | `targetUserId`, `role` |
| `MEMBER_ROLE_CHANGED` | Membership role update | `REQUIRED` | `targetUserId`, `fromRole`, `toRole` |
| `MEMBER_REMOVED` | Membership soft removal (`REMOVED`) | `REQUIRED` | `targetUserId`, `removedRole` |

Every audit row captures `correlation_id` from `MDC` (`CorrelationIdContext.CORRELATION_ID_MDC_KEY`) and `ip_address` from `HttpServletRequest.getRemoteAddr()`.
