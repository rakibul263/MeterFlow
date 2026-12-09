# Phase 12 — Implementation Assessment: Admin Dashboard & Customer Portal

**Authoritative Reference**: Phase 0 Architecture (`docs/architecture/*`), Implemented Backend Modules (`Phases 1–11`), Flyway Schema (`V1`–`V11`).

---

## 1. Existing UI & Asset Foundation Inventory
Inspection of the repository confirmed the following baseline state before Phase 12 implementation:
- **Build & Starter Stack (`pom.xml`)**: Spring Boot `4.0.10`, Java `21`, Spring Modulith `2.0.8`, Spring Web MVC (`spring-boot-starter-webmvc`), Spring Security + OAuth2 Resource Server JWT, Springdoc OpenAPI UI (`3.0.2`). **`spring-boot-starter-thymeleaf` is NOT yet declared in `pom.xml`** (verified compatible `4.0.10` starter downloaded cleanly into local `.m2`).
- **Templates & Static Assets**: Neither `src/main/resources/templates/` nor `src/main/resources/static/` exists yet.
- **Reporting & UI Module (`com.meterflow.reporting`)**: Currently contains only [package-info.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/reporting/package-info.java) and [api/package-info.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/reporting/api/package-info.java), reserved by Phase 0 (`docs/architecture/architecture-overview.md`) to house read-only cross-module reporting queries and Thymeleaf UI MVC controllers.
- **Charting & Tooling**: Node/npm are intentionally absent from the repository toolchain (`pom.xml` + `Dockerfile`). Rather than introducing npm/webpack/React or external internet CDN dependencies that fail in air-gapped environments, Phase 12 will deliver zero-dependency modular Vanilla JS components including a lightweight accessible HTML5 Canvas/SVG charting component (`charts.js` paired with screen-reader `<table>` fallbacks).

---

## 2. Backend APIs Available for Integration (Phases 2–11 Audit)
All functional business operations are already implemented across 26 REST controllers:
- **Identity & Organizations (`identity`, `customer`)**:
  - `POST /api/v1/auth/{register,login,refresh,logout}`, `GET/PATCH /api/v1/users/me`, `PATCH /api/v1/users/me/password`
  - `POST/GET /api/v1/organizations`, `GET/PATCH /api/v1/organizations/{id}`, `/members/**`
  - `GET/PATCH /api/v1/platform/organizations/**` (`PLATFORM_ADMIN`)
- **Metering & Aggregations (`metering`)**:
  - `POST/GET/PATCH/PUT /api/v1/metrics/**`, `POST /api/v1/metrics/{id}/archive`
  - `POST /api/v1/usage-events/batch`, `GET /api/v1/usage/events`
  - `GET /api/v1/usage/aggregations`, `/{id}/trace`, `POST /recompute`, `GET /runs/{runId}`
- **Pricing Engine (`catalogue`)**:
  - `POST/GET /api/v1/pricing-plans/**`, versions (`POST/GET/PUT/validate/publish/archive`), `POST/GET /api/v1/pricing/calculations/**`
- **Subscriptions (`subscription`)**:
  - `POST/GET /api/v1/subscriptions/**`, `PUT /trial-configurations`, `/{id}/{periods,history,prorations,activate,start-trial,changes,pause,resume,cancel}`
- **Billing & Invoices (`invoicing`)**:
  - `POST/GET /api/v1/billing-runs/**`, `/{runId}/{items,retry}`
  - `GET /api/v1/invoices/**` (`lines`, `trace`, `history`), `POST /api/v1/invoices/{id}/finalize`
  - `POST/PUT/GET /api/v1/tax-rules/**`
- **Credits & Corrections (`credits`)**:
  - `GET/POST /api/v1/customers/{id}/credits/**` (`ledger`, `grants`, `adjustments`, `status`, `reconcile`), `POST /api/v1/credits/expirations/run`, `GET/POST /api/v1/invoices/{id}/credits/**`
  - `POST/GET /api/v1/credit-notes/**` (`submit`, `approve`, `finalize`, `void`, `reverse`, `refund-records`)
  - `POST/GET /api/v1/disputes/**`, `POST/GET /api/v1/correction-requests/**`, `POST/GET /api/v1/late-event-adjustments/**`
- **Live Spend, Budgets & Notifications (`livespend`, `notification`)**:
  - `GET /api/v1/customer/spend/{current,breakdown,history}`, `GET /api/v1/customers/{id}/live-spend`, `POST /api/v1/customer/spend/refresh`
  - `POST/GET/PATCH/DELETE /api/v1/customer/budgets/**` (`/consumption`, `/alerts`), `GET /api/v1/customer/alerts`
  - `GET /api/v1/customer/notifications`, `POST .../read`
- **Payments & Dunning (`payments`)**:
  - `POST /api/v1/payments/invoices/{id}/pay`, `GET /api/v1/payments/**`, `GET /invoices/{id}/summary`, `POST /{id}/resolve-review`
  - `GET /api/v1/dunning/**`, `POST /{id}/write-off`, `POST /run-due-retries`, `GET/POST /customers/{id}/payment-account/**`
  - `POST/GET/DELETE /api/v1/platform/payments/mock-scenarios/**` (`PLATFORM_ADMIN`)
- **Webhooks & Simulator (`webhook`, `simulation`)**:
  - `POST/GET/PATCH/DELETE /api/v1/customer/webhook-endpoints/**`, `POST .../rotate-secret`
  - `GET/POST /api/v1/customer/webhook-deliveries/**` (`attempts`, `replay`, `dispatch-due`)
  - `POST/GET /api/v1/admin/pricing-simulations/**`, `POST /{id}/rerun`

---

## 3. Identified Gaps & Narrowly Scoped Backend Adjustments
1. **Thymeleaf Starter**: Add `org.springframework.boot:spring-boot-starter-thymeleaf` to `pom.xml`.
2. **Dual-Channel Browser Session Auth Without Unsafe Browser Token Storage**:
   - `SecurityConfig` currently uses `SessionCreationPolicy.STATELESS` with `.csrf(disable)` and accepts only `Authorization: Bearer <token>` on `/api/v1/**`. Storing JWTs or refresh tokens in `localStorage`/`sessionStorage` would violate Section 6 ("Do not store sensitive authentication credentials in unsafe browser storage").
   - **Solution**: Export a tiny `UiAuthenticationApi` in `identity::api` delegating to `AuthService`, create `UiAuthController` in `reporting` for form `POST /login` & `POST /logout` storing the authenticated `SecurityContext` and opaque refresh token strictly inside server-side `HttpSession` (`HttpOnly`, `SameSite=Lax` `JSESSIONID` cookie). Update `SecurityConfig` cleanly (preserving its 4 constructor parameters so all `@WebMvcTest` slices continue working untouched) to enforce CSRF (`HttpSessionCsrfTokenRepository`) on browser sessions while keeping Bearer/API-key `/api/v1/**` calls CSRF-exempt, and routing unauthenticated UI requests to `/login` (`?expired=true` when session expired) and HTML `AccessDeniedException` to `/forbidden`.
3. **Read-Only Reporting & Organization Customer Directory Endpoints (`com.meterflow.reporting`)**:
   - No `customers` table exists in `V2`–`V11` (`organizations` holds SaaS tenant accounts; end-customer UUIDs are recorded per `organization_id` across `subscriptions`, `invoices`, `usage_events`, `usage_aggregations`, `credit_accounts`, `customer_budgets`, `customer_payment_accounts`, and `payments`).
   - Individual module controllers lack a unified org-wide KPI overview, searchable distinct `customerId` directory, Customer 360 projection, and usage/revenue reporting series needed by Sections 7.1, 7.2, 8.1, and Reports.
   - **Minimal Read-Only Addition**: Implement `ReportingQueryService` and `ReportingController` in `com.meterflow.reporting` exposing `/api/v1/reporting/admin-overview`, `/api/v1/reporting/customers`, `/api/v1/reporting/customers/{customerId}`, `/api/v1/reporting/usage-series`, and `/api/v1/reporting/customer-overview`. These execute strictly read-only SQL/module-API aggregations partitioned by `currency` (`BDT`/`USD` never summed together) and scoped strictly by `organization_id`. Zero database migrations or mutable financial tables are added.

---

## 4. Admin / Customer Role Separation Mapping
Aligned cleanly to existing Phase 2 RBAC (`PlatformRole` + `OrganizationPermissionPolicy`):
- **Customer Portal (`/portal/**`)**: Accessible to all active org members (`VIEWER`, `DEVELOPER`, `BILLING_ADMIN`, `ADMIN`, `OWNER`). Mutating actions are conditionally shown and backend-enforced per `OrganizationPermission` (`VIEWER` receives pure read-only customer visibility + safe notification ack / spend refresh; never sees Admin routes, mock scenario controls, or credit grant forms).
- **Admin Dashboard (`/admin/**`)**: Blocked (`403 /forbidden`) for `VIEWER`. Restricted to privileged roles (`OWNER`, `ADMIN`, `BILLING_ADMIN`, `DEVELOPER`, `PLATFORM_ADMIN`), with sub-navigation and mutation buttons scoped accurately by `BILLING_MANAGE`, `API_INTEGRATION_MANAGE`, `ORG_UPDATE`/`MEMBER_*`, and `PLATFORM_ADMIN`.

---

## 5. UI Architecture & Constraints
- **Module**: All UI page controllers (`UiAuthController`, `AdminPortalController`, `CustomerPortalController`, `UiGlobalModelAdvice`) and read-only reporting endpoints (`ReportingController`) reside inside `com.meterflow.reporting` (zero circular dependencies with existing 13 modules).
- **Zero Duplicate Math**: UI passes inputs verbatim as decimal strings/ISO-8601 UTC timestamps to `/api/v1/**` and formats server-returned strings without JavaScript floating-point arithmetic.
- **Host Environment Note**: Local verification workstation presently has an unresponsive Docker daemon and constrained disk space (`~510 MiB` free on `/System/Volumes/Data`). All Maven builds, Thymeleaf template rendering, MockMvc web/security slice suites, critical workflow integration tests (mocked/in-memory MVC & service suites), responsive CSS/JS checks, and static validation will execute rigorously, and live Docker Compose runtime status will be tested and reported honestly without fabrication.
