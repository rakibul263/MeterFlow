# Authentication, Profile, and Organization API Reference (Phase 2)

All responses use `application/json`; errors return RFC 9457 Problem Details (`application/problem+json`) containing `type`, `title`, `status`, `detail`, `instance`, `errorCode`, `timestamp`, `correlationId`, and optional `errors` field-validation list.

---

## 1. Public Authentication Endpoints (`/api/v1/auth`)

### `POST /api/v1/auth/register` — Register & Provision Initial Organization (`201 Created`)
- **Auth**: Public (`permitAll`), rate-limited (`register`).
- **Request Body (`RegisterRequest`)**:
  - `firstName` (`NotBlank`, max 100)
  - `lastName` (`NotBlank`, max 100)
  - `email` (`NotBlank`, `Email`)
  - `password` (`NotBlank`, 12–128 chars; checked by `PasswordPolicyValidator`)
  - `organizationName` (`NotBlank`, 2–150 chars)
  - `organizationSlug` (optional, lowercase `[a-z0-9]+(?:-[a-z0-9]+)*`, max 120)
- **Response (`AuthResponse`)**: `{ "user": UserSummary, "organization": OrganizationSummary (currentUserRole="OWNER"), "tokens": AuthTokenPair }`
- **Error Codes**: `400 VALIDATION_FAILED`, `400 WEAK_PASSWORD`, `409 EMAIL_ALREADY_REGISTERED`, `409 ORGANIZATION_SLUG_CONFLICT`, `429 RATE_LIMIT_EXCEEDED` (+ `Retry-After`).

### `POST /api/v1/auth/login` — Credential Login (`200 OK`)
- **Auth**: Public (`permitAll`), rate-limited (`login`).
- **Request Body (`LoginRequest`)**: `{ "email", "password" }`
- **Response (`LoginResponse`)**: `{ "user": UserSummary, "tokens": AuthTokenPair }`
- **Error Codes**: `401 INVALID_CREDENTIALS` (generic across unknown email, bad password, or suspended/disabled user), `429 RATE_LIMIT_EXCEEDED`.

### `POST /api/v1/auth/refresh` — Rotate Refresh Token (`200 OK`)
- **Auth**: Public (`permitAll`), rate-limited (`refresh`).
- **Request Body (`RefreshTokenRequest`)**: `{ "refreshToken" }`
- **Response (`LoginResponse`)**: `{ "user": UserSummary, "tokens": AuthTokenPair }` (issues rotated `refreshToken` in same `familyId` + fresh Bearer JWT).
- **Error Codes**: `401 INVALID_REFRESH_TOKEN`, `401 TOKEN_REUSE_DETECTED` (revokes entire token family permanently), `429 RATE_LIMIT_EXCEEDED`.

### `POST /api/v1/auth/logout` — Revoke Refresh Token (`204 No Content`)
- **Auth**: Public (`permitAll`).
- **Request Body (`RefreshTokenRequest`)**: `{ "refreshToken" }`

---

## 2. Authenticated Self-Service Profile Endpoints (`/api/v1/users/me`)

Requires `Authorization: Bearer <accessToken>`.

| Method & Path | Purpose | Request Body | Response |
|---|---|---|---|
| `GET /api/v1/users/me` | Fetch current user profile | — | `200 UserProfileResponse` |
| `PATCH /api/v1/users/me` | Update permitted profile fields | `UpdateProfileRequest` (`firstName`, `lastName`, `displayName`) | `200 UserProfileResponse` |
| `PATCH /api/v1/users/me/password` | Rotate password & revoke all active refresh tokens | `ChangePasswordRequest` (`currentPassword`, `newPassword`) | `204 No Content` |

---

## 3. Customer Organization & Membership Endpoints (`/api/v1/organizations`)

Requires `Authorization: Bearer <accessToken>` and (for `/{organizationId}/**`) an `ACTIVE` membership on an `ACTIVE` organization.

| Method & Path | Permission Required | Request Body | Response |
|---|---|---|---|
| `POST /api/v1/organizations` | Authenticated user | `CreateOrganizationRequest` | `201 OrganizationSummary` (`OWNER`) |
| `GET /api/v1/organizations?page=0&size=20` | Authenticated user (`size` capped at 100) | — | `200 PagedResponse<OrganizationSummary>` |
| `GET /api/v1/organizations/{organizationId}` | `ORG_READ` | — | `200 OrganizationSummary` |
| `PATCH /api/v1/organizations/{organizationId}` | `ORG_UPDATE` (`OWNER`, `ADMIN`) | `UpdateOrganizationRequest` | `200 OrganizationSummary` |
| `POST /api/v1/organizations/{organizationId}/members` | `MEMBER_ADD` (`OWNER`, `ADMIN`) | `AddMemberRequest` (`email`, `role`) | `201 OrganizationMemberResponse` |
| `GET /api/v1/organizations/{organizationId}/members` | `MEMBER_READ` | Query `page`, `size` | `200 PagedResponse<OrganizationMemberResponse>` |
| `GET /api/v1/organizations/{organizationId}/members/{memberId}` | `MEMBER_READ` | — | `200 OrganizationMemberResponse` |
| `PATCH /api/v1/organizations/{organizationId}/members/{memberId}/role` | `MEMBER_ROLE_MANAGE` (`OWNER`, `ADMIN`) | `ChangeMemberRoleRequest` (`role`) | `200 OrganizationMemberResponse` |
| `DELETE /api/v1/organizations/{organizationId}/members/{memberId}` | `MEMBER_REMOVE` (`OWNER`, `ADMIN`) | — | `204 No Content` |

---

## 4. Platform Administration Endpoints (`/api/v1/platform/organizations`)

Requires `Authorization: Bearer <accessToken>` with `PlatformRole.PLATFORM_ADMIN` (`ROLE_PLATFORM_ADMIN`).

| Method & Path | Purpose | Request Body | Response |
|---|---|---|---|
| `GET /api/v1/platform/organizations?page=0&size=20` | List all platform organizations | — | `200 PagedResponse<OrganizationSummary>` |
| `PATCH /api/v1/platform/organizations/{organizationId}/status` | Set organization `status` (`ACTIVE`, `SUSPENDED`, `DEACTIVATED`) | `UpdateOrganizationStatusRequest` | `200 OrganizationSummary` |
