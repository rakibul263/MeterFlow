# Billing, Invoice & Tax Rule REST API Reference (Phase 7)

All Phase 7 endpoints require JWT Bearer authentication (`@SecurityRequirement(name = "BearerAuth")`), resolve tenant membership strictly server-side via [InvoicingOrganizationContextResolver.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/InvoicingOrganizationContextResolver.java) (`X-Organization-Id`), enforce `1 <= size <= 100` pagination, and return RFC 9457 Problem Details errors.

## 1. Billing Run Endpoints ([BillingRunController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/api/BillingRunController.java))

| Method & Route | Permission | Purpose | Key Error Cases |
|---|---|---|---|
| `POST /api/v1/billing-runs` | `BILLING_MANAGE` | Initiate partitioned Spring Batch billing run (`Idempotency-Key` supported, `201 Created`) | `403 ACCESS_DENIED`, `409 IDEMPOTENCY_CONFLICT`, `422 INVOICE_INVARIANT_VIOLATION` |
| `GET /api/v1/billing-runs` | `ORG_READ` | Paginated listing (`status`, `page`, `size`) | `400 VALIDATION_FAILED`, `401 AUTHENTICATION_REQUIRED` |
| `GET /api/v1/billing-runs/{runId}` | `ORG_READ` | Retrieve single billing run summary | `404 BILLING_RUN_NOT_FOUND` (incl. cross-tenant) |
| `GET /api/v1/billing-runs/{runId}/items` | `ORG_READ` | Paginated per-subscription staging & failure report (`status`, `page`, `size`) | `404 BILLING_RUN_NOT_FOUND` |
| `POST /api/v1/billing-runs/{runId}/retry` | `BILLING_MANAGE` | Restart failed/stopped batch execution or retry failed items (`PARTIAL_FAILURE`) | `403 ACCESS_DENIED`, `404 BILLING_RUN_NOT_FOUND`, `409 BILLING_RUN_INVALID_STATE` |

---

## 2. Invoice Endpoints ([InvoiceController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/api/InvoiceController.java))

| Method & Route | Permission | Purpose | Key Error Cases |
|---|---|---|---|
| `GET /api/v1/invoices` | `ORG_READ` | Filterable paginated listing (`customerId`, `subscriptionId`, `status`, `billingRunId`) | `400 VALIDATION_FAILED`, `401 AUTHENTICATION_REQUIRED` |
| `GET /api/v1/invoices/{invoiceId}` | `ORG_READ` | Fetch single invoice header | `404 INVOICE_NOT_FOUND` (incl. cross-tenant) |
| `GET /api/v1/invoices/{invoiceId}/lines` | `ORG_READ` | Fetch ordered invoice line items | `404 INVOICE_NOT_FOUND` |
| `GET /api/v1/invoices/{invoiceId}/trace` | `ORG_READ` | Single-call explanation trace joining pricing calculation, aggregations, proration, and tax | `404 INVOICE_NOT_FOUND` |
| `GET /api/v1/invoices/{invoiceId}/history` | `ORG_READ` | Paginated invoice state transition & failure history | `404 INVOICE_NOT_FOUND` |
| `POST /api/v1/invoices/{invoiceId}/finalize` | `BILLING_MANAGE` | Idempotently validate, allocate invoice number, freeze totals, and emit outbox event | `403 ACCESS_DENIED`, `404 INVOICE_NOT_FOUND`, `409 INVOICE_IMMUTABLE`, `409 IDEMPOTENCY_CONFLICT` |

---

## 3. Tax Rule Endpoints ([TaxRuleController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/api/TaxRuleController.java))

| Method & Route | Permission | Purpose | Key Error Cases |
|---|---|---|---|
| `POST /api/v1/tax-rules` | `BILLING_MANAGE` | Register effective-dated tax/VAT rule (`201 Created`) | `400 VALIDATION_FAILED`, `403 ACCESS_DENIED`, `409 TAX_RULE_CONFLICT`, `422 INVALID_TAX_CONFIGURATION` |
| `GET /api/v1/tax-rules` | `ORG_READ` | Paginated organization tax rules (`active`, `page`, `size`) | `400 VALIDATION_FAILED`, `401 AUTHENTICATION_REQUIRED` |
| `GET /api/v1/tax-rules/{taxRuleId}` | `ORG_READ` | Fetch single tax rule | `404 TAX_RULE_NOT_FOUND` |
| `PUT /api/v1/tax-rules/{taxRuleId}` | `BILLING_MANAGE` | Update rule (historical finalized invoice snapshots remain immutable) | `403 ACCESS_DENIED`, `404 TAX_RULE_NOT_FOUND`, `422 INVALID_TAX_CONFIGURATION` |
