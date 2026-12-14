# Phase 12 — UI Architecture

## 1. Architectural Strategy (Server-Rendered Shell + Progressive Vanilla JS)
MeterFlow Phase 12 extends the existing Spring Modulith modular monolith (`com.meterflow.reporting`) with an integrated, zero-build, server-rendered **Spring Boot MVC + Thymeleaf** presentation layer paired with **HTML5, custom CSS design tokens, and modular Vanilla JavaScript**:
- **Single Deployment Artifact**: No separate Node/React/Next.js frontend server or second backend exists. All templates live in [src/main/resources/templates/](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/templates) and static assets in [src/main/resources/static/](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/static), packaged natively inside the MeterFlow JAR.
- **No Frontend Financial Math**: Monetary computations, tax rules, tier pricing, proration calculations, credit ledger balances, and live-spend estimation execute strictly inside Phase 1–11 backend services using `BigDecimal` / `Money` (`HALF_EVEN`). JavaScript validates syntax/inputs client-side only for responsiveness and formats server strings verbatim through `MeterFlowFmt.formatMoney(...)`.

---

## 2. Backend Presentation & Read-Only Reporting Module (`com.meterflow.reporting`)
- **UI MVC Controllers**:
  - [UiAuthController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/reporting/api/UiAuthController.java): Handles `/`, `/login`, `/register`, `/logout`, `/ui/context/organization`, `/unauthorized`, `/forbidden`, and `/session-expired`.
  - [AdminPortalController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/reporting/api/AdminPortalController.java): Serves all 20 `/admin/**` views via [UiSessionContextService.requireAdminWorkspace](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/reporting/application/UiSessionContextService.java).
  - [CustomerPortalController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/reporting/api/CustomerPortalController.java): Serves all 12 `/portal/**` views scoped to the active organization and customer context.
  - [UiMvcExceptionHandler.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/reporting/api/UiMvcExceptionHandler.java): High-precedence `@ControllerAdvice` translating MVC `AccessDeniedException` -> `redirect:/forbidden`, `AuthenticationException` -> `redirect:/login`, and UI `MeterFlowException` -> safe HTML error views (`error/error.html`) without exposing stack traces.
- **Read-Only Reporting REST Endpoints**:
  - [ReportingController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/reporting/api/ReportingController.java) exposes `/api/v1/reporting/admin-overview`, `/customers`, `/customers/{customerId}`, `/usage-series`, and `/customer-overview`, backed by [ReportingQueryService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/reporting/application/ReportingQueryService.java) and [ReportingJdbcRepository.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/reporting/infrastructure/ReportingJdbcRepository.java).

---

## 3. Dual-Channel Authentication & CSRF Architecture
Implemented in [SecurityConfig.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/security/SecurityConfig.java) without disturbing stateless Phase 2–11 API integrations:
1. **Browser UI Channel (Server HttpSession + Synchronizer CSRF)**:
   - `POST /login` validates credentials via [UiAuthenticationApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/identity/api/UiAuthenticationApi.java) and binds the authenticated `SecurityContext` + opaque refresh token exclusively inside the server `HttpSession` using `HttpOnly`, `SameSite=Lax` cookie `METERFLOW_SESSION`.
   - **Zero JWT or refresh tokens are stored in `localStorage`, `sessionStorage`, or rendered HTML**.
   - `HttpSessionCsrfTokenRepository` renders `<meta name="_csrf" ...>` inside [head.html](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/templates/fragments/head.html); [api-client.js](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/static/js/core/api-client.js) automatically sends `X-CSRF-TOKEN` + `X-Organization-Id` on all state-changing requests.
   - `POST /logout` revokes the backend refresh token, invalidates `HttpSession`, clears security context, and expires `METERFLOW_SESSION` (`MaxAge=0`).
2. **Stateless API Channel**:
   - Requests bearing `Authorization: Bearer <token>`, `X-API-Key`, `/api/v1/auth/**`, or lacking a browser session remain CSRF-exempt and preserve RFC 9457 `application/problem+json` `401` / `403` responses.

---

## 4. Shared Layout Shell & Frontend Modules
- **Shared Templates**:
  - [head.html](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/templates/fragments/head.html): Viewport meta, CSRF/workspace/RBAC meta tags (`mf-org-id`, `mf-customer-id`, `mf-can-billing`, `mf-can-integrations`, etc.), and shared JS bundle import.
  - [shell.html](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/templates/fragments/shell.html): Authenticated sidebar (`ADMIN` 16 links / `PORTAL` 11 links), workspace switcher, top bar (mobile drawer toggle, breadcrumbs, notification pill, org switcher form, user chip, sign-out POST), `<main id="main-content">`, live toast region, and accessible `<dialog>` modals (`#mf-confirm-dialog`, `#mf-secret-dialog`, `#mf-detail-dialog`).
- **Frontend JS Layer**:
  - [formatters.js](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/static/js/core/formatters.js): HTML escaping (`escapeHtml`), comma-grouped decimal money formatting (`BDT ৳` / `USD $`), quantities, percentages, UTC ISO formatting, short UUIDs.
  - [api-client.js](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/static/js/core/api-client.js): Unified `fetch` wrapper with `AbortController` obsolete-read cancellation, 15s timeout, `401` -> `/session-expired` redirect, RFC 9457 field error normalization, and `newIdempotencyKey(...)`.
  - [ui.js](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/static/js/components/ui.js): Status badge map, skeleton loader, empty/error states with retry handlers, accessible paginated tables, toasts, and confirm/secret/detail dialogs.
  - [charts.js](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/static/js/components/charts.js): Zero-dependency HiDPI Canvas bar chart with `.sr-only` data `<table>` fallback.
  - [app-shell.js](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/static/js/core/app-shell.js): Mobile sidebar drawer toggle, Escape dismissal, and org selector submission.
