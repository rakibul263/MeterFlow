# Phase 12 — Navigation, Route Protection & RBAC Matrix

## 1. Authentication & Session Routes
Implemented in [UiAuthController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/reporting/api/UiAuthController.java) and [SecurityConfig.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/security/SecurityConfig.java):
- `GET /`: Redirects unauthenticated visitors to `/login`; routes `VIEWER` to `/portal`, privileged organization members (`DEVELOPER`, `FINANCE`, `BILLING_ADMIN`, `ADMIN`, `OWNER`) and `PLATFORM_ADMIN` to `/admin`.
- `GET /login`, `POST /login`: CSRF-protected login form backed by `UiAuthenticationApi`. Binds `METERFLOW_SESSION` HttpOnly cookie without returning tokens to client scripts.
- `GET /register`, `POST /register`: CSRF-protected tenant onboarding via `OrganizationOnboardingApi`, logging newly registered Owners directly into `/admin`.
- `POST /logout`: CSRF-protected logout revoking backend refresh token, invalidating HTTP session, clearing `SecurityContext`, and expiring `METERFLOW_SESSION`.
- `POST /ui/context/organization`: Validates active org membership (`findActiveOrganizationIds`) and updates server session `METERFLOW_ACTIVE_ORG_ID` and `METERFLOW_ACTIVE_CUSTOMER_ID`.
- `/unauthorized` (`401`), `/forbidden` (`403`), `/session-expired` (`401`): Branded Thymeleaf error pages cleanly separated from RFC 9457 JSON `/api/**` responses.

---

## 2. Workspace & Role Permission Enforcement Matrix
Backend permissions remain mandatory authority via Phase 2 `OrganizationPermissionPolicy` (`ORG_READ`, `BILLING_MANAGE`, `API_INTEGRATION_MANAGE`, `MEMBER_READ`, `ORG_UPDATE`) and `@PreAuthorize("hasRole('PLATFORM_ADMIN')")`. UI capability flags (`UiWorkspaceContext`) act as a matching usability layer so inaccessible controls are hidden gracefully.

| Role | `/admin/**` Views | `/api/v1/reporting/admin-overview` & `customers` | `/portal/**` Views | Billing Write Controls (`metrics`, `plans`, `subs`, `runs`, `invoices`, `credits`, `budgets`, `pay`) | Webhook Mutations (`endpoints`, `rotate-secret`, `replay`) | Platform Mock Controls (`/platform/payments/mock-scenarios`) |
|---|---|---|---|---|---|---|
| Unauthenticated | Redirect `/login` | `401` JSON | Redirect `/login` | `401` JSON | `401` JSON | `401` JSON |
| `VIEWER` | Redirect `/forbidden` (`403`) | `403` JSON | Allowed | Denied (`403`) & Hidden | Denied (`403`) & Hidden | Denied (`403`) & Hidden |
| `DEVELOPER` | Allowed | Allowed | Allowed | Read-Only / Denied (`403`) & Hidden | Allowed | Denied (`403`) & Hidden |
| `FINANCE` / `BILLING_ADMIN` | Allowed | Allowed | Allowed | Allowed | Denied (`403`) & Hidden | Denied (`403`) & Hidden |
| `ADMIN` / `OWNER` | Allowed | Allowed | Allowed | Allowed | Allowed | Denied (`403`) & Hidden |
| `PLATFORM_ADMIN` | Allowed | Allowed (tenant orgs) | Allowed | Platform-scoped rules | Platform-scoped rules | Allowed (when mock endpoint enabled) |

*Note*: Customer Portal users (`/portal/**`) never render or reference `/api/v1/platform/payments/mock-scenarios`, preserving strict separation between test sandbox administration and customer billing workflows.
