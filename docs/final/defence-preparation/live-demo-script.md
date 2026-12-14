# Live System Demonstration Script (`4m 30s`)

**Environment:** Local Docker Compose (`compose.yaml` with `SPRING_PROFILES_ACTIVE=dev`) listening at `http://localhost:8080`.  
**Pre-Demo Terminal Setup:** Ensure `docker compose ps` shows `healthy` on `meterflow-postgres`, `meterflow-redis`, and `meterflow-app`. Never hardcode personal credentials into scripts; set `export DEMO_PASS="<interactive-pass>"` in your shell before beginning.

---

## Step 1 — Readiness & Enforced Module Verification (`0:00 – 0:45`)

```bash
curl -fsS http://localhost:8080/actuator/health/readiness
```
**Expected Outcome:** HTTP `200 OK` with JSON `{"status":"UP","components":{"db":{"status":"UP"},"redis":{"status":"UP"}...}}` proving PostgreSQL 17, Redis 7, and Flyway (`V1`–`V12`) initialized cleanly.

---

## Step 2 — Register Tenant Operator & Authenticate (`0:45 – 1:15`)

```bash
DEMO_PASS="${DEMO_PASS:-DemoDefence#2026}"
EMAIL="panel-demo-$(date +%s)@example.test"

curl -fsS -X POST http://localhost:8080/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d "{\"email\":\"$EMAIL\",\"password\":\"$DEMO_PASS\",\"fullName\":\"Defence Operator\"}"

TOKEN=$(curl -fsS -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d "{\"email\":\"$EMAIL\",\"password\":\"$DEMO_PASS\"}" | python3 -c "import sys,json; print(json.load(sys.stdin)['accessToken'])")

ORG_ID=$(curl -fsS -X POST http://localhost:8080/api/v1/organizations \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d "{\"name\":\"Panel Demo Org\",\"slug\":\"panel-demo-$(date +%s)\",\"defaultCurrency\":\"BDT\"}" | python3 -c "import sys,json; print(json.load(sys.stdin)['id'])")
```

---

## Step 3 — Define Metric, Ingest Batch, Replay & Show Conflict Isolation (`1:15 – 2:30`)

```bash
curl -fsS -X POST http://localhost:8080/api/v1/metrics \
  -H "Authorization: Bearer $TOKEN" -H "X-Organization-Id: $ORG_ID" \
  -H "Content-Type: application/json" \
  -d '{"code":"API_CALLS","name":"API Calls","unit":"calls","aggregationType":"SUM","status":"ACTIVE"}'

CUST_ID="019446b0-0000-7000-8000-000000000201"
KEY="demo-key-$(date +%s)"

# 1. Fresh Batch -> Expect HTTP 202 ACCEPTED
curl -i -sS -X POST http://localhost:8080/api/v1/usage-events/batch \
  -H "Authorization: Bearer $TOKEN" -H "X-Organization-Id: $ORG_ID" \
  -H "Content-Type: application/json" \
  -d "{\"events\":[{\"customerId\":\"$CUST_ID\",\"metricCode\":\"API_CALLS\",\"quantity\":500,\"eventTimestamp\":\"$(date -u +%Y-%m-%dT%H:%M:%SZ)\",\"idempotencyKey\":\"$KEY\",\"properties\":{\"region\":\"asia\"}}]}"

# 2. Exact Retry -> Expect HTTP 202 with DUPLICATE_IGNORED
curl -sS -X POST http://localhost:8080/api/v1/usage-events/batch \
  -H "Authorization: Bearer $TOKEN" -H "X-Organization-Id: $ORG_ID" \
  -H "Content-Type: application/json" \
  -d "{\"events\":[{\"customerId\":\"$CUST_ID\",\"metricCode\":\"API_CALLS\",\"quantity\":500,\"eventTimestamp\":\"$(date -u +%Y-%m-%dT%H:%M:%SZ)\",\"idempotencyKey\":\"$KEY\",\"properties\":{\"region\":\"asia\"}}]}"

# 3. Altered Payload on Same Key -> Expect HTTP 207 Multi-Status (IDEMPOTENCY_CONFLICT)
curl -i -sS -X POST http://localhost:8080/api/v1/usage-events/batch \
  -H "Authorization: Bearer $TOKEN" -H "X-Organization-Id: $ORG_ID" \
  -H "Content-Type: application/json" \
  -d "{\"events\":[{\"customerId\":\"$CUST_ID\",\"metricCode\":\"API_CALLS\",\"quantity\":9999,\"eventTimestamp\":\"$(date -u +%Y-%m-%dT%H:%M:%SZ)\",\"idempotencyKey\":\"$KEY\",\"properties\":{\"region\":\"asia\"}}]}"
```
**Key Talking Point:** Because ingestion uses `ON CONFLICT (organization_id, idempotency_key) DO NOTHING` paired with a canonical SHA-256 `payload_hash`, exact retries stay idempotent while altered payloads with a reused key fail loudly (`207` conflict) without corrupting billing state.

---

## Step 4 — Admin Dashboard, Billing Trace, Simulator & Customer Live Spend (`2:30 – 4:30`)

1. **Swagger Inspection (quick fallback proof):** Show `http://localhost:8080/swagger-ui.html` displaying all 27 REST API controller contracts.
2. **Admin Portal (`http://localhost:8080/admin`):** Log in via `http://localhost:8080/login` -> tour `/admin/metrics`, `/admin/pricing-plans`, `/admin/billing-runs`, `/admin/invoices` (highlight calculation trace breakdown from `GET /api/v1/invoices/{invoiceId}/trace`), and `/admin/simulator` (compare historical usage across plan versions without modifying invoices).
3. **Customer Portal (`http://localhost:8080/portal`):** Inspect `/portal/spend` (highlight explicit `ESTIMATE` badge & freshness timestamp), `/portal/budgets` (`50%`/`80%`/`100%` alerts), and `/portal/credits` (append-only credit ledger).

---

## Fallback & Recovery Plan During Live Demo

| Contingency | Immediate Recovery Action |
|---|---|
| Docker app port `8080` busy or slow startup | Run `docker compose logs -n 50 meterflow-app` or execute live JUnit Testcontainers suite (`mvn -B -o -Dtest=Phase12UiAndReportingIT test`) to demonstrate PG 17 + Redis 7 E2E live in terminal |
| Browser CSRF/session confusion switching roles | Open one Incognito window for `/portal` and regular window for `/admin` (separate `METERFLOW_SESSION` cookies) |
| Panel requests live proof of QA4 Open/Closed extensibility | Run `mvn -B -o -Dtest=PricingExtensionAndContractTest test` in `~3s` and open [`PricingExtensionAndContractTest.java`](../../../src/test/java/com/meterflow/PricingExtensionAndContractTest.java) showing `CustomPeakSurchargeStrategy` |
