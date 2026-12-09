# Authorization & RBAC Model (Phase 2)

## 1. Strict Authority Separation

MeterFlow maintains two orthogonal authorization planes so platform governance and customer tenant membership never bleed into each other:

| Plane | Enum | Storage / Source | Scope |
|---|---|---|---|
| Platform Authority | `PlatformRole` (`USER`, `PLATFORM_ADMIN`) | `users.platform_role` column + verified DB lookup in `JwtTokenService` | Internal platform administration routes (`/api/v1/platform/**`) |
| Organization Membership Role | `OrganizationRole` (`OWNER`, `ADMIN`, `BILLING_ADMIN`, `DEVELOPER`, `VIEWER`) | `organization_memberships` table | Tenant-scoped endpoints (`/api/v1/organizations/{organizationId}/**`) |

Key invariants enforced in code and tests:
1. Self-service registration (`POST /api/v1/auth/register`) unconditionally assigns `PlatformRole.USER` (`UserAccountService.registerUser`); clients cannot specify `platformRole`.
2. `@PreAuthorize("hasRole('PLATFORM_ADMIN')")` guards `PlatformOrganizationController`. Standard customer users (`PlatformRole.USER`, even organization `OWNER`s) receive HTTP `403 ACCESS_DENIED`.
3. Conversely, holding `PlatformRole.PLATFORM_ADMIN` grants **zero implicit membership** inside customer organizations. Accessing `/api/v1/organizations/{organizationId}` without an `ACTIVE` row in `organization_memberships` fails with HTTP `403 ACCESS_DENIED`.

---

## 2. Organization Permission Matrix

Permissions (`OrganizationPermission`) are mapped centrally in `com.meterflow.customer.api.OrganizationPermissionPolicy`:

| Permission | `OWNER` | `ADMIN` | `BILLING_ADMIN` | `DEVELOPER` | `VIEWER` |
|---|:---:|:---:|:---:|:---:|:---:|
| `ORG_READ` | Yes | Yes | Yes | Yes | Yes |
| `ORG_UPDATE` | Yes | Yes | No | No | No |
| `MEMBER_READ` | Yes | Yes | Yes | Yes | Yes |
| `MEMBER_ADD` | Yes | Yes | No | No | No |
| `MEMBER_ROLE_MANAGE` | Yes | Yes | No | No | No |
| `MEMBER_REMOVE` | Yes | Yes | No | No | No |
| `BILLING_MANAGE` *(future)* | Yes | No | Yes | No | No |
| `API_INTEGRATION_MANAGE` *(future)* | Yes | No | No | Yes | No |

`OrganizationPermission.BILLING_MANAGE` and `API_INTEGRATION_MANAGE` are reserved explicitly in Phase 2 so downstream modules (`catalogue`, `subscription`, `invoicing`, `payments`, `metering`) can enforce permissions through `OrganizationAccessApi.requirePermission(...)` without redesigning RBAC tables.

---

## 3. Centralized Enforcement Flow (`OrganizationAuthorizationService`)

Every tenant-scoped controller action delegates through `OrganizationAuthorizationService.authorize(organizationId, permission)`:

1. Resolves current `AuthenticatedActor` via `CurrentActorAccessor.getRequiredActor()`.
2. Loads membership via `OrganizationMembershipJpaRepository.findByOrganizationIdAndUserId(organizationId, actor.userId())`, filtering for `MembershipStatus.ACTIVE`. Missing, `SUSPENDED`, or `REMOVED` memberships throw Spring Security `AccessDeniedException` (HTTP `403`).
3. Loads the `Organization` aggregate and checks `organization.isActive()`. Non-active (`SUSPENDED`, `DEACTIVATED`) tenants throw `CustomerException(CustomerErrorCode.ORGANIZATION_INACTIVE)` (HTTP `403`, `errorCode = ORGANIZATION_INACTIVE`).
4. Verifies `OrganizationPermissionPolicy.hasPermission(membership.getRole(), permission)`; otherwise throws `AccessDeniedException` (HTTP `403`).

---

## 4. Privilege Escalation & Governance Guards

`OrganizationPermissionPolicy` and `OrganizationMembershipService` enforce strict mutation rules on `/api/v1/organizations/{organizationId}/members`:

- **Owner-Only Owner Assignment**: Only `OWNER` can add a new `OWNER`, promote any member to `OWNER`, change an existing `OWNER`'s role, or remove an `OWNER`. Attempts by `ADMIN` return HTTP `403` (`ROLE_ESCALATION_FORBIDDEN`).
- **Self-Modification Guard**: Neither `OWNER` nor `ADMIN` may change their own role (`PATCH .../role`) or remove themselves (`DELETE .../members/{memberId}`). Attempts fail with HTTP `403` (`SELF_ROLE_MODIFICATION_FORBIDDEN`).
- **Final Active Owner Protection**: Before demoting an `OWNER` or removing an `OWNER`, `OrganizationMembershipService.assertNotFinalActiveOwner` acquires a `PESSIMISTIC_WRITE` row lock (`findByOrganizationIdAndRoleAndStatusForUpdate`) over active `OWNER` rows. If no other active `OWNER` exists, the operation fails with HTTP `409 Conflict` (`FINAL_OWNER_PROTECTED`), preventing concurrent requests from leaving an organization ownerless.
- **Organization Cross-ID Isolation**: Member lookups use `findByIdAndOrganizationId(memberId, organizationId)` so passing another tenant's `memberId` returns HTTP `404` (`MEMBER_NOT_FOUND`).
