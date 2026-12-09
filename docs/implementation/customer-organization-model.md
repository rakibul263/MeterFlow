# Customer Organization & Onboarding Model (Phase 2)

## 1. Entity Relationships

```mermaid
erDiagram
    USERS ||--o{ REFRESH_TOKENS : owns
    USERS ||--o{ ORGANIZATION_MEMBERSHIPS : holds
    ORGANIZATIONS ||--o{ ORGANIZATION_MEMBERSHIPS : contains
    USERS {
        uuid id PK
        varchar email UK
        varchar password_hash
        varchar platform_role
        varchar status
        bigint version
    }
    ORGANIZATIONS {
        uuid id PK
        varchar name
        varchar slug UK
        varchar status
        varchar contact_email
        varchar country_code
        varchar timezone
        bigint version
    }
    ORGANIZATION_MEMBERSHIPS {
        uuid id PK
        uuid organization_id FK
        uuid user_id FK
        varchar role
        varchar status
        timestamptz joined_at
        bigint version
    }
    AUDIT_LOGS {
        uuid id PK
        uuid actor_user_id
        varchar actor_role
        uuid organization_id
        varchar action
        varchar entity_type
        uuid entity_id
        jsonb metadata
    }
```

---

## 2. Customer Aggregate (`Organization`)

`com.meterflow.customer.domain.Organization` represents a SaaS customer tenant persisted in `organizations`:

- **Status Lifecycle (`OrganizationStatus`)**: `ACTIVE`, `SUSPENDED`, `DEACTIVATED`.
  - Newly registered or created organizations start in `ACTIVE`.
  - `PlatformOrganizationController` allows `PLATFORM_ADMIN` actors to transition statuses via `PATCH /api/v1/platform/organizations/{organizationId}/status`, emitting `ORGANIZATION_STATUS_CHANGED` to `audit_logs`.
  - `OrganizationJpaRepository.findAccessibleByUserId` filters out `DEACTIVATED` organizations from user organization listings, while `OrganizationAuthorizationService` blocks tenant operations on any non-`ACTIVE` organization with `ORGANIZATION_INACTIVE` (`403`).
- **Profile Attributes**: `name`, `legalName`, `contactEmail` (normalized lowercase), `contactPhone`, `countryCode` (2-character uppercase ISO 3166-1 alpha-2 stored as `VARCHAR(2)`), `timezone` (defaults to `UTC`). Partial updates preserve omitted fields while allowing blank-to-null clearing for optional fields (`legalName`, `contactPhone`, `countryCode`).
- **Concurrency**: Optimistic locking via `@Version long version`; concurrent update conflicts translate to HTTP `409` (`InfrastructureErrorCode.CONFLICT`).

---

## 3. Slug Generation & Uniqueness

`SlugGenerator` provides deterministic URL-safe organization slugs:

- **Explicit Slug (`normalizeExplicit`)**: Trims and lowercases explicit slugs and validates against `^[a-z0-9]+(?:-[a-z0-9]+)*$` (max length 120). Duplicate explicit slugs fail with HTTP `409` (`ORGANIZATION_SLUG_CONFLICT`).
- **Derived Slug (`fromName`)**: Performs Unicode NFD decomposition, strips combining diacritics, replaces non-alphanumeric runs with single hyphens, trims edge hyphens, caps base slug length at `80` characters (falling back to `"org"`), and appends random UUID suffix segments if the base slug already exists.
- **Database Enforcement**: Unique constraint `uq_organizations_slug` acts as the final concurrency guard (`saveAndFlush(org)` catching `DataIntegrityViolationException` -> `ORGANIZATION_SLUG_CONFLICT`).

---

## 4. Membership Model & Reactivation

`OrganizationMembership` joins `organizations` and `users` with a database-enforced unique constraint `uq_org_membership_org_user (organization_id, user_id)`:

- **Roles (`OrganizationRole`)**: `OWNER`, `ADMIN`, `BILLING_ADMIN`, `DEVELOPER`, `VIEWER`.
- **Statuses (`MembershipStatus`)**: `ACTIVE`, `SUSPENDED`, `REMOVED`.
- **Adding Existing Users**: `OrganizationMembershipService.addMember` requires an existing user looked up via `UserIdentityApi.findByEmail(request.email())`.
  - If an `ACTIVE` or `SUSPENDED` membership already exists, it fails with HTTP `409` (`MEMBERSHIP_ALREADY_EXISTS`).
  - If a previously `REMOVED` membership exists for `(organizationId, userId)`, `reactivateWithRole(role, now)` reactivates it with updated `joinedAt` and versioned audit logging (`MEMBER_ADDED`), avoiding unique-key collisions while keeping membership history auditable.

---

## 5. Atomic Self-Service Onboarding (`OnboardingService`)

`POST /api/v1/auth/register` executes inside `@Transactional OnboardingService.register`:

1. Enforces registration rate limit (`AuthRateLimiter` via `UserIdentityApi.checkRegistrationRateLimit(clientIp)`).
2. Creates and flushes the user identity (`PlatformRole.USER`) via `UserIdentityApi.registerUser(...)`, catching race-condition duplicate emails immediately (`409 EMAIL_ALREADY_REGISTERED`).
3. Creates the initial `Organization` (`OrganizationStatus.ACTIVE`) and initial `OWNER` `OrganizationMembership` via `OrganizationService.createOrganizationForUser(...)`, auditing `ORGANIZATION_CREATED`.
4. Issues initial HS256 JWT access token + SHA-256-hashed opaque refresh token via `UserIdentityApi.issueTokensForUser(...)`.

Any validation or slug conflict exception rolls back the entire transaction cleanly so partial orphan users or ownerless organizations cannot be persisted.
