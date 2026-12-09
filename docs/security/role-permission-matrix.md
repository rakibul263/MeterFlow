# Role-Permission Matrix & Customer Isolation Rules

This matrix defines explicit authorization rules across MeterFlow's four RBAC roles plus scoped Machine API Keys.

---

## 1. Role Definitions

| Role | Scope | Primary Persona |
|---|---|---|
| `SUPER_ADMIN` | Global Platform | Platform owner / root security administrator |
| `ADMIN` | Global Commercial & Configuration | SaaS business administrator managing plans, metrics, tax rules, customers |
| `BILLING_OPERATOR` | Global Operational Billing | Finance/billing ops managing runs, credit notes, dunning, and webhooks |
| `CUSTOMER` | **Strictly Self-Tenant (`actor.customerId == target.customerId`)** | Customer organization portal user |

---

## 2. Capability & Endpoint Authorization Matrix

Legend: **ALLOW** = Full global access | **SELF** = Allowed only when `target.customerId.equals(actor.customerId)` | **DENY** = HTTP `403 Forbidden`

| Domain Capability / Endpoint Group | `SUPER_ADMIN` | `ADMIN` | `BILLING_OPERATOR` | `CUSTOMER` | Machine `X-API-Key` |
|---|---|---|---|---|---|
| **User & Role Governance** (`POST /users`, role edits) | ALLOW | ALLOW (except granting `SUPER_ADMIN`) | DENY | DENY | DENY |
| **API Key Issuance / Revocation** (`/api-keys`) | ALLOW | ALLOW | DENY | SELF (own tenant keys) | DENY |
| **Customer Creation & Profile Admin** (`POST /customers`, `GET /customers`) | ALLOW | ALLOW | READ ONLY (`GET`) | SELF (`GET /{id}`) | DENY |
| **Customer Budgets** (`PUT/GET /customers/{id}/budgets`) | ALLOW | ALLOW | READ ONLY (`GET`) | SELF (read/write own) | DENY |
| **Metric Catalogue** (`POST/PUT /metrics`, `GET /metrics`) | ALLOW | ALLOW | READ ONLY (`GET`) | READ ONLY (`GET`) | DENY |
| **Usage Event Batch Ingestion** (`POST /usage-events/batch`) | ALLOW | ALLOW | DENY | DENY (use scoped API key) | **SCOPE: `usage:write`** (tenant-bound if key tied to customer) |
| **Usage Events & Aggregations Query** (`GET /customers/{id}/usage-*`) | ALLOW | ALLOW | ALLOW | SELF | DENY |
| **Pricing Plans & Plan Versions** (`POST/PUT/publish /pricing-plans/**`) | ALLOW | ALLOW | READ ONLY (`GET`) | READ ONLY (`GET` published) | DENY |
| **Tax Rules Management** | ALLOW | ALLOW | READ ONLY | DENY | DENY |
| **Subscriptions Lifecycle** (create, upgrade, downgrade, pause, resume, cancel) | ALLOW | ALLOW | READ ONLY (`GET`) | SELF (create/manage own; plan migration admin-only) | DENY |
| **Plan Version Migration** (`POST /subscriptions/{id}/migrate`) | ALLOW | ALLOW | DENY | DENY | DENY |
| **Billing Runs** (`POST /billing-runs`, `/restart`, `GET /billing-runs/**`) | ALLOW | ALLOW | ALLOW | DENY | DENY |
| **Invoices Read & 1-Call Explain** (`GET /invoices/**`, `/explain`) | ALLOW | ALLOW | ALLOW | SELF | DENY |
| **Manual Invoice Finalization** (`POST /invoices/{id}/finalize`) | ALLOW | ALLOW | ALLOW | DENY | DENY |
| **Credit Notes & Invoice Adjustments** (`POST /invoices/{id}/credit-notes`) | ALLOW | ALLOW | ALLOW | DENY | DENY |
| **Prepaid Credit Top-Up / Grant** (`POST /customers/{id}/credits`) | ALLOW | ALLOW | ALLOW | DENY (read ledger via SELF `GET`) | DENY |
| **Manual Invoice Payment** (`POST /payments/invoices/{id}/pay`) | ALLOW | ALLOW | ALLOW | SELF | DENY |
| **Dunning Monitoring** (`GET /dunning`) | ALLOW | ALLOW | ALLOW | SELF | DENY |
| **Live Spend Query** (`GET /customers/{id}/live-spend`) | ALLOW | ALLOW | ALLOW | SELF | **SCOPE: `live-spend:read`** (SELF) |
| **Pricing Simulation** (`POST /simulations/plan-comparison`) | ALLOW | ALLOW | ALLOW | DENY | DENY |
| **Webhook Endpoints & Replay** (`/webhooks/**`) | ALLOW | ALLOW | ALLOW (deliveries/replay) | SELF (own endpoints, deliveries, replay) | DENY |
| **Operational Reporting & Actuator Metrics** (`/reports/**`, `/actuator/prometheus`) | ALLOW | ALLOW (`/reports/**`) | ALLOW (`/reports/**`) | DENY | DENY |

---

## 3. Enforcement Mechanism for Customer Isolation (IDOR Prevention)
1. **Unforgeable Tenant Claim**: `CUSTOMER` users resolve `customerId` exclusively from the authenticated JWT/Session principal loaded from `customer_users` in PostgreSQL. Any query/header specifying a different `customerId` is checked against `actor.customerId()`.
2. **Repository-Level Tenant Scoping**: Queries invoked by `CUSTOMER` principals pass `actor.customerId()` directly into SQL `WHERE customer_id = :customerId` predicates.
3. **Opaque Cross-Tenant Resource Responses**: When Customer A requests `/api/v1/invoices/{invoiceOfCustomerB}`, MeterFlow responds with `403 Forbidden` (on explicit `/customers/{otherId}/...` routes) or `404 Not Found` (when querying by opaque UUID where confirming resource existence would leak tenant metadata).
