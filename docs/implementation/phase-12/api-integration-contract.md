# Phase 12 — UI API Integration Contract

All frontend requests execute via [api-client.js](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/static/js/core/api-client.js) over same-origin `fetch` using `credentials: "same-origin"`, automatic `X-Organization-Id` injection (`meta[name="mf-org-id"]`), and Synchronizer CSRF token (`X-CSRF-TOKEN` from `meta[name="_csrf"]`) on `POST`, `PUT`, `PATCH`, and `DELETE`.

---

## 1. Phase 12 Read-Only Reporting Endpoints (`ReportingController`)
Implemented in [ReportingController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/reporting/api/ReportingController.java) under `/api/v1/reporting`:

| Method | Path | Access Policy | Purpose & Key Response Contract |
|---|---|---|---|
| `GET` | `/api/v1/reporting/admin-overview` | `ORG_READ`, non-`VIEWER` (or `PLATFORM_ADMIN`) | Returns `AdminOverviewResponse`: subscription counts by state, draft/finalized invoice counts, **per-currency maps** (`finalizedInvoicedAmountByCurrency`, `outstandingInvoiceAmountByCurrency`, `availableCreditBalanceByCurrency`), payment/dunning standing counts, webhook health counts, recent runs/failures/alerts, UTC `generatedAt`. |
| `GET` | `/api/v1/reporting/customers` | `ORG_READ`, non-`VIEWER` (or `PLATFORM_ADMIN`) | Paginated `PagedResponse<CustomerDirectoryItemResponse>` filtered by optional `query` (UUID substring) and `paymentStanding` (`ACTIVE`, `PAST_DUE`, `SUSPENDED`), bounded `size <= 100`. |
| `GET` | `/api/v1/reporting/customers/{customerId}` | `ORG_READ`, non-`VIEWER` (or `PLATFORM_ADMIN`) | Returns `Customer360Response` composing `CustomerPaymentAccountResponse`, `List<SubscriptionResponse>`, recent `InvoiceResponse`s, payment failures, `CreditAccountResponse`s, `BudgetResponse`s, `UsageSeriesPointResponse`s, and non-final `LiveSpendEstimateResponse`. |
| `GET` | `/api/v1/reporting/usage-series` | `ORG_READ` | Returns `List<UsageSeriesPointResponse>` filtered by optional `customerId`, `metricCode`, `granularity` (`HOURLY`, `DAILY`, `MONTHLY`, `BILLING_PERIOD`), bounded `limit <= 200`. |
| `GET` | `/api/v1/reporting/customer-overview` | `ORG_READ` | Returns `CustomerPortalOverviewResponse` assembling active live spend estimate, subscriptions, budgets, recent threshold alerts, invoices, currency-separated outstanding payables, payment standing, credits, usage series, and `unreadNotificationsCount`. |

---

## 2. Error Handling, Pagination & Idempotency Conventions
- **RFC 9457 Problem Details**: Every `/api/v1/**` error payload (`title`, `detail`, `errorCode`, optional `fieldErrors[]`) is normalized by `MeterFlowApi.request(...)` and rendered in accessible `role="alert"` banners (`MeterFlowUi.formatApiErrorHtml`).
- **401 Session Expiry Redirect**: Any `401` response or redirect toward `/login` / `/session-expired` during interactive browser fetches redirects immediately to `/session-expired`.
- **Standard Pagination**: Consumes `PagedResponse<T>` (`content[]`, `page.{number, size, totalElements, totalPages, hasNext, hasPrevious}`) through `MeterFlowUi.renderPagination`.
- **Client-Side Idempotency Keys**: Critical write calls (`POST /api/v1/subscriptions`, `POST /api/v1/subscriptions/{id}/*`, `POST /api/v1/billing-runs`, `POST /api/v1/customers/{id}/credits/grants`, `POST /api/v1/invoices/{id}/credits/apply`, `POST /api/v1/payments/invoices/{id}/pay`, `POST /api/v1/customer/budgets`, `POST /api/v1/customer/webhook-deliveries/{id}/replay`, `POST /api/v1/invoices/{id}/disputes`) attach unique `Idempotency-Key` headers generated via `window.crypto.randomUUID()`.

---

## 3. Existing Phases 2–11 APIs Consumed Directly Without Duplication
- **Identity & Organizations**: `/api/v1/users/me/**`, `/api/v1/organizations/**`, `/api/v1/platform/organizations/**`.
- **Metering & Aggregation**: `/api/v1/metrics/**`, `/api/v1/usage-events/batch`, `/api/v1/usage/events`, `/api/v1/usage/aggregations/**`.
- **Catalogue, Subscriptions & Invoicing**: `/api/v1/pricing-plans/**`, `/api/v1/subscriptions/**`, `/api/v1/billing-runs/**`, `/api/v1/invoices/**`, `/api/v1/tax-rules/**`.
- **Credits, Live Spend & Notifications**: `/api/v1/customers/{id}/credits/**`, `/api/v1/credit-notes/**`, `/api/v1/disputes/**`, `/api/v1/late-event-adjustments/**`, `/api/v1/customer/spend/**`, `/api/v1/customer/budgets/**`, `/api/v1/customer/alerts`, `/api/v1/customer/notifications/**`.
- **Payments, Dunning, Webhooks & Simulator**: `/api/v1/payments/**`, `/api/v1/dunning/**`, `/api/v1/customers/{id}/payment-account/**`, `/api/v1/platform/payments/mock-scenarios/**`, `/api/v1/customer/webhook-endpoints/**`, `/api/v1/customer/webhook-deliveries/**`, `/api/v1/admin/pricing-simulations/**`.
