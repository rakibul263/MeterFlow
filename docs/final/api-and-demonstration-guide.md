# API Reference & End-to-End Demonstration Guide

MeterFlow exposes **27 versioned REST API controllers** under `/api/v1/**`, **3 Thymeleaf browser controllers** (`/login`, `/admin/**`, `/portal/**`), and interactive OpenAPI documentation (`/swagger-ui.html`, `/v3/api-docs` enabled on `dev`/`local`). All API errors conform to **RFC 9457 `ProblemDetail`** (`application/problem+json`), and tenant endpoints require Bearer JWT plus membership verification via `X-Organization-Id` (or actor-derived organization context).

---

## 1. Verified REST API Endpoint Groups

| Domain Area | Base Path(s) | Key Operations |
|---|---|---|
| **Identity & Auth** | `/api/v1/auth`, `/api/v1/users/me` | `POST /register`, `POST /login`, `POST /refresh`, `POST /logout`; `GET/PATCH /users/me`, `PATCH /password` |
| **Organizations & RBAC** | `/api/v1/organizations`, `/api/v1/platform/organizations` | Tenant org CRUD, member invites & role management (`OWNER..VIEWER`), platform org status patch |
| **Metric Catalogue** | `/api/v1/metrics` | `POST/GET /metrics`, `PATCH/PUT /{metricId}`, `POST /{metricId}/archive` (`SUM`, `COUNT`, `MAXIMUM`, `UNIQUE_COUNT`, `LATEST_VALUE` + filters) |
| **Usage Ingestion** | `/api/v1/usage/events/batch`, `/api/v1/usage-events/batch`, `/api/v1/usage/events` | Batch ingest (`<= 1,000` events, returning `202 Accepted` or `207 Multi-Status`), paginated raw event listing |
| **Aggregation Engine** | `/api/v1/usage/aggregations` | Query aggregations, `GET /{aggregationId}/trace`, `POST /recompute`, `GET /runs/{runId}` |
| **Pricing Catalogue & Engine** | `/api/v1/pricing-plans`, `/api/v1/pricing/calculations` | Plan & immutable version lifecycle (`/versions`, `/validate`, `/publish`, `/archive`); direct calculation & `GET /{calculationId}/trace` |
| **Subscriptions** | `/api/v1/subscriptions` | Create, trial config, `GET /{id}/periods`, `history`, `prorations`, `activate`, `start-trial`, immediate/scheduled `changes`, `pause`, `resume`, `cancel` |
| **Billing, Invoices & Tax** | `/api/v1/billing-runs`, `/api/v1/invoices`, `/api/v1/tax-rules` | Launch & retry batch `billing-runs`, inspect `items`, inspect invoices & `lines`, **single-call `GET /invoices/{id}/trace`**, `POST /{id}/finalize`, tax rules |
| **Credits & Corrections** | `/api/v1/customers/{id}/credits`, `/api/v1/credit-notes`, `/api/v1/disputes`, `/api/v1/correction-requests`, `/api/v1/late-event-adjustments` | Prepaid grants, append-only ledger, invoice credit application, draft-to-finalized credit notes, dispute workflow, approval-gated corrections, late usage settlements |
| **Live Spend & Budgets** | `/api/v1/customer/spend/*`, `/api/v1/customers/{id}/live-spend`, `/api/v1/customer/budgets`, `/api/v1/customer/alerts` | Current estimate (`ESTIMATE`), metric breakdown, history, forced refresh, budgets CRUD & `50%`/`80%`/`100%` alerts |
| **Payments & Dunning** | `/api/v1/payments`, `/api/v1/dunning`, `/api/v1/platform/payments/mock-scenarios` | `POST /invoices/{id}/pay`, `resolve-review`, Day `1/3/7` `run-due-retries`, `write-off`, `hold`/`release-hold`, deterministic mock rule configuration |
| **Notifications** | `/api/v1/customer/notifications` | `GET /notifications`, `POST /{notificationId}/read` |
| **Webhooks** | `/api/v1/customer/webhook-endpoints`, `/api/v1/customer/webhook-deliveries` | Endpoint CRUD, `POST /{endpointId}/rotate-secret`, delivery logs, `attempts`, `POST /{deliveryId}/replay`, `dispatch-due` |
| **Pricing Simulator** | `/api/v1/admin/pricing-simulations` | `POST /`, `GET /`, `GET /{simulationId}`, `POST /{simulationId}/rerun` (read-only comparative simulation) |
| **UI & Reporting** | `/api/v1/reporting/*`, `/admin/*`, `/portal/*`, `/login`, `/register` | Overview summaries, customer listings, Chart.js usage series, Thymeleaf Admin Dashboard & Customer Portal |

---

## 2. Step-by-Step Local API & UI Demonstration Walkthrough

> All commands below target a locally running `docker compose up --build -d` stack at `http://localhost:8080` (`SPRING_PROFILES_ACTIVE=dev`). Replace placeholder passwords interactively at demo time; never hardcode shared credentials in source files.

### Step A — Verify Stack Readiness & OpenAPI
```bash
curl -fsS http://localhost:8080/actuator/health/readiness
```
Browse `http://localhost:8080/swagger-ui.html` to confirm live schema discovery across all 14 modules.

### Step B — Register & Obtain JWT Access Token
```bash
DEMO_PASS="${DEMO_PASS:-DemoStrong#2026}"
curl -sS -X POST http://localhost:8080/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d "{\"email\":\"demo-owner@example.test\",\"password\":\"$DEMO_PASS\",\"fullName\":\"Demo Owner\"}"

TOKEN=$(curl -sS -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d "{\"email\":\"demo-owner@example.test\",\"password\":\"$DEMO_PASS\"}" | python3 -c "import sys,json; print(json.load(sys.stdin)['accessToken'])")
```

### Step C — Create Organization, Metric & Verify Idempotent Ingestion
```bash
ORG_ID=$(curl -sS -X POST http://localhost:8080/api/v1/organizations \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"name":"Acme Cloud Demo","slug":"acme-cloud-demo","defaultCurrency":"BDT"}' | python3 -c "import sys,json; print(json.load(sys.stdin)['id'])")

curl -sS -X POST http://localhost:8080/api/v1/metrics \
  -H "Authorization: Bearer $TOKEN" -H "X-Organization-Id: $ORG_ID" \
  -H "Content-Type: application/json" \
  -d '{"code":"API_TOKENS","name":"AI Tokens","unit":"tokens","aggregationType":"SUM","status":"ACTIVE"}'

# Submit usage batch and immediately replay identical idempotencyKey -> returns ACCEPTED then DUPLICATE_IGNORED
CUST_ID="019446b0-0000-7000-8000-000000000101"
BATCH="{\"events\":[{\"customerId\":\"$CUST_ID\",\"metricCode\":\"API_TOKENS\",\"quantity\":2500,\"eventTimestamp\":\"2026-12-09T10:00:00Z\",\"idempotencyKey\":\"demo-evt-001\",\"properties\":{\"region\":\"ap-south\"}}]}"
curl -sS -X POST http://localhost:8080/api/v1/usage-events/batch -H "Authorization: Bearer $TOKEN" -H "X-Organization-Id: $ORG_ID" -H "Content-Type: application/json" -d "$BATCH"
curl -sS -X POST http://localhost:8080/api/v1/usage-events/batch -H "Authorization: Bearer $TOKEN" -H "X-Organization-Id: $ORG_ID" -H "Content-Type: application/json" -d "$BATCH"
```

### Step D — Browser Walkthrough (`/admin` and `/portal`)
1. Open `http://localhost:8080/login` and sign in with the registered account (`METERFLOW_SESSION` CSRF cookie active).
2. Navigate to **`/admin/overview`**, **`/admin/metrics`**, **`/admin/pricing-plans`**, **`/admin/billing-runs`**, **`/admin/invoices`**, and **`/admin/simulator`** to inspect live charts, plan versions, traceable invoices, and plan comparison scenarios.
3. Navigate to **`/portal/overview`**, **`/portal/spend`**, **`/portal/budgets`**, and **`/portal/invoices`** to demonstrate real-time customer spend estimates (`ESTIMATE` badging), 50%/80%/100% budget alerts, credit balance history, and downloadable invoice tracebacks.
