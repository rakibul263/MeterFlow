# REST API Contract Specification (`/api/v1`)

> **Phase 0 Constraint**: This document specifies the complete REST contract baseline. No controllers are implemented in Phase 0.

---

## 1. Global Conventions

### API Versioning
- **URI Path Versioning**: All Phase 1–14 REST endpoints mount under `/api/v1`.
- Breaking structural changes in future releases introduce `/api/v2` cleanly without breaking existing SDK or webhook integrations; additive backward-compatible fields remain under `/api/v1`.

### Pagination Conventions
- **Standard Offset Pagination** (Administrative & moderate result sets):
  - Query parameters: `?page=0&size=20&sort=createdAt,desc` (`page >= 0`, `1 <= size <= 100`, default `size=20`).
  - Response envelope:
    ```json
    {
      "content": [],
      "page": {
        "number": 0,
        "size": 20,
        "totalElements": 145,
        "totalPages": 8,
        "hasNext": true,
        "hasPrevious": false
      }
    }
    ```
- **Keyset (Cursor) Pagination** (High-volume `usage-events` ledger):
  - Query parameters: `?afterTimestamp=2026-12-01T00:00:00Z&afterId=0194...&limit=100` (`1 <= limit <= 500`).
  - Response includes `nextCursor` (`afterTimestamp`, `afterId`, `hasMore`) avoiding costly SQL `OFFSET` scans.

### Idempotency Header Convention
- Non-telemetry mutating POST commands (`subscriptions`, `credits`, `credit-notes`, `payments`, `billing-runs`) accept/require `Idempotency-Key: <uuid-or-client-key>` (max 128 chars), persisted in `idempotency_records`.
- Batch usage ingestion enforces item-level `idempotencyKey` per `(customerId, idempotencyKey)` inside `usage_events`.

---

## 2. Endpoint Specifications by Domain Group

### 2.1 Authentication & API Keys (`identity`)
| Method & URL | Purpose | Roles | Request Fields | Response Fields | Validation / Idempotency / Errors |
|---|---|---|---|---|---|
| `POST /api/v1/auth/login` | Authenticate user and issue JWT pair | `PUBLIC` | `email`, `password` | `accessToken`, `refreshToken`, `expiresInSeconds`, `actor` (`userId`, `roles`, `customerId`) | `@Email`, `@NotBlank`. Errors: `400`, `401`, `429` (rate limit). |
| `POST /api/v1/auth/refresh` | Rotate access/refresh token | `PUBLIC` | `refreshToken` | New token pair | `@NotBlank`. Errors: `401`. |
| `POST /api/v1/users` | Create internal or customer portal user | `SUPER_ADMIN`, `ADMIN` (cannot assign `SUPER_ADMIN` unless `SUPER_ADMIN`) | `email`, `password`, `fullName`, `roles[]`, `customerId` (if `CUSTOMER`) | `userId`, `email`, `roles`, `customerId`, `status` | Password `>= 12` chars; valid customer if `CUSTOMER`. Errors: `400`, `403`, `404`, `409`. |
| `POST /api/v1/api-keys` | Issue scoped machine API key | `SUPER_ADMIN`, `ADMIN`, `CUSTOMER` (own customer only) | `customerId`, `name`, `scopes[]`, `expiresAt` | `apiKeyId`, `keyPrefix`, `plainTextKey` (shown once), `scopes` | `Idempotency-Key` optional. Errors: `400`, `403`, `404`. |
| `DELETE /api/v1/api-keys/{keyId}` | Revoke API key | `SUPER_ADMIN`, `ADMIN`, `CUSTOMER` (own) | Path `keyId` | `204 No Content` | Tenant check enforced. Errors: `403`, `404`. |

### 2.2 Customers & Budgets (`customer`)
| Method & URL | Purpose | Roles | Request Fields | Response Fields | Validation / Idempotency / Errors |
|---|---|---|---|---|---|
| `POST /api/v1/customers` | Register customer with billing & tax profiles | `SUPER_ADMIN`, `ADMIN` | `externalRef`, `legalName`, `defaultCurrency` (`BDT`/`USD`), `billingProfile`, `taxProfile` | Full `CustomerResponse` (`id`, `status`, profiles) | `externalRef` unique, currency in `{BDT, USD}`, `billingAnchorDay 1..28`. `Idempotency-Key`. Errors: `400`, `409`. |
| `GET /api/v1/customers` | Paginated customer listing | `SUPER_ADMIN`, `ADMIN`, `BILLING_OPERATOR` | Query `status`, `currency`, `page`, `size`, `sort` | `PagedResponse<CustomerSummary>` | Standard pagination (`size <= 100`). Errors: `401`, `403`. |
| `GET /api/v1/customers/{customerId}` | Retrieve customer details | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` (self) | Path `customerId` | `CustomerResponse` | IDOR check (`customerId == actor.customerId`). Errors: `403`, `404`. |
| `PUT /api/v1/customers/{customerId}/budgets` | Set/update monthly spend budget & alerts | `ADMIN`, `CUSTOMER` (self) | `monthlyLimitAmount`, `currency`, `alert50Enabled`, `alert80Enabled`, `alert100Enabled` | `BudgetResponse` (`id`, `monthlyLimitAmount`, flags) | `monthlyLimitAmount > 0`; `currency == customer.defaultCurrency`. Errors: `400`, `403`, `422`. |
| `GET /api/v1/customers/{customerId}/budgets` | View active customer budget | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` (self) | Path `customerId` | `BudgetResponse` | Tenant check. Errors: `403`, `404`. |

### 2.3 Billable Metrics (`metering`)
| Method & URL | Purpose | Roles | Request Fields | Response Fields | Validation / Idempotency / Errors |
|---|---|---|---|---|---|
| `POST /api/v1/metrics` | Create configurable billable metric & filters | `SUPER_ADMIN`, `ADMIN` | `code`, `sourceMetricCode`, `name`, `aggregationType` (`SUM|COUNT|MAXIMUM|UNIQUE_COUNT|LATEST_VALUE`), `valueProperty`, `uniqueKeyProperty`, `filters[]` | `MetricResponse` (`id`, `code`, `filters[]`, `active`) | `uniqueKeyProperty` required iff `UNIQUE_COUNT`; valid filter operators. Errors: `400`, `409`, `422`. |
| `GET /api/v1/metrics` | List metrics | `SUPER_ADMIN`, `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` | Query `active`, `page`, `size` | `PagedResponse<MetricResponse>` | Standard pagination. Errors: `401`. |
| `PUT /api/v1/metrics/{metricId}` | Update metric filters/metadata | `SUPER_ADMIN`, `ADMIN` | `name`, `filters[]`, `active` | Updated `MetricResponse` | Changing `aggregationType` blocked once billed (`409`). Errors: `400`, `404`, `409`. |

### 2.4 Usage Ingestion & Querying (`metering`)
| Method & URL | Purpose | Roles | Request Fields | Response Fields | Validation / Idempotency / Errors |
|---|---|---|---|---|---|
| `POST /api/v1/usage-events/batch` | Ingest up to 1,000 raw usage events | `ADMIN`, `API_KEY (usage:write)` | `events[]` (`customerId`, `metricCode`, `quantity`, `eventTimestamp`, `idempotencyKey`, `properties{}`) | `acceptedCount`, `duplicateCount`, `rejectedCount`, `results[]` | Array size `1..1000`; `quantity >= 0`; `idempotencyKey` max 128; partial acceptance (`202` if 0 rejected, `207` if partial). Idempotent via `(customerId, idempotencyKey)`. Errors: `400`, `401`, `403`, `429`. |
| `GET /api/v1/customers/{customerId}/usage-events` | Query raw ingested usage events (audit/drilldown) | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` (self) | Query `metricCode`, `from`, `to`, `status`, `afterTimestamp`, `afterId`, `limit` | Cursor-paged `UsageEventSummary[]` | Keyset pagination (`limit <= 500`); IDOR guard. Errors: `400`, `403`, `404`. |
| `GET /api/v1/customers/{customerId}/usage-aggregations` | Query current/historical aggregated metric totals | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` (self) | Query `subscriptionId`, `periodId`, `metricCode`, `page`, `size` | `PagedResponse<UsageAggregationResponse>` | Standard pagination; IDOR guard. Errors: `403`, `404`. |

### 2.5 Pricing Plans & Versions (`catalogue`)
| Method & URL | Purpose | Roles | Request Fields | Response Fields | Validation / Idempotency / Errors |
|---|---|---|---|---|---|
| `POST /api/v1/pricing-plans` | Create logical pricing plan | `SUPER_ADMIN`, `ADMIN` | `code`, `name`, `description`, `currency` (`BDT|USD`) | `PricingPlanResponse` | Unique `code`; currency immutable after creation. Errors: `400`, `409`. |
| `GET /api/v1/pricing-plans` | List pricing plans | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` | Query `currency`, `active`, `page`, `size` | `PagedResponse<PricingPlanResponse>` | Standard pagination. |
| `POST /api/v1/pricing-plans/{planId}/versions` | Create new `DRAFT` plan version with charges, tiers, allowances, min commitment | `SUPER_ADMIN`, `ADMIN` | `billingCycle`, `effectiveFrom`, `charges[]` (`chargeType`, `metricCode`, `configuration`, `tiers[]`, `freeAllowance`, `proratable`, `taxable`), `minimumCommitment`, `trialConfig` | `PricingPlanVersionResponse` (`id`, `versionNumber`, `status: DRAFT`, `charges[]`) | Validates tier bounds continuity (`lower < upper`, no gaps/overlaps) and registered `chargeType` in `ChargeCalculatorRegistry`. Errors: `400`, `404`, `422`. |
| `PUT /api/v1/pricing-plans/{planId}/versions/{versionId}` | Edit `DRAFT` version before publishing | `SUPER_ADMIN`, `ADMIN` | Same as create version | Updated `PricingPlanVersionResponse` | Fails with `409 PLAN_VERSION_IMMUTABLE` if already `PUBLISHED`/`DEPRECATED`. |
| `POST /api/v1/pricing-plans/{planId}/versions/{versionId}/publish` | Publish version (locks immutability) | `SUPER_ADMIN`, `ADMIN` | Optional `effectiveFrom` | `PricingPlanVersionResponse` (`status: PUBLISHED`, `publishedAt`) | Must contain `>= 1` valid charge. Errors: `404`, `409`, `422`. |
| `GET /api/v1/pricing-plans/{planId}/versions` | View version history | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` | Query `status`, `page`, `size` | `PagedResponse<PricingPlanVersionSummary>` | Standard pagination. |

### 2.6 Subscriptions (`subscription`)
| Method & URL | Purpose | Roles | Request Fields | Response Fields | Validation / Idempotency / Errors |
|---|---|---|---|---|---|
| `POST /api/v1/subscriptions` | Create subscription (trial or immediate active) | `ADMIN`, `CUSTOMER` (self) | `customerId`, `pricingPlanVersionId`, `seatCount`, `startAt`, `startTrial` | `SubscriptionResponse` (`id`, `status`, `currency`, `currentPeriodStart`, `currentPeriodEnd`) | Plan version must be `PUBLISHED`; `plan.currency == customer.defaultCurrency`. `Idempotency-Key` required. Errors: `400`, `403`, `404`, `409`, `422`. |
| `GET /api/v1/subscriptions/{subscriptionId}` | Fetch subscription & current items/changes | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` (self) | Path `subscriptionId` | `SubscriptionResponse` + `historySummary` | Tenant isolation check. Errors: `403`, `404`. |
| `POST /api/v1/subscriptions/{subscriptionId}/upgrade` | Upgrade plan version (`IMMEDIATE` w/ proration or `END_OF_PERIOD`) | `ADMIN`, `CUSTOMER` (self) | `targetPlanVersionId`, `timing`, `seatCount` | `SubscriptionChangeResponse` (`prorationCreditAmount`, `prorationChargeAmount`, `status`) | Currency must match; state must be `ACTIVE` or `TRIALING`; `Idempotency-Key` required. Errors: `400`, `403`, `409`, `422`. |
| `POST /api/v1/subscriptions/{subscriptionId}/downgrade` | Downgrade plan version (`IMMEDIATE` or `END_OF_PERIOD`) | `ADMIN`, `CUSTOMER` (self) | `targetPlanVersionId`, `timing`, `seatCount` | `SubscriptionChangeResponse` | Same validation & `Idempotency-Key`. |
| `POST /api/v1/subscriptions/{subscriptionId}/migrate` | Migrate subscription to newer plan version (FR10) | `SUPER_ADMIN`, `ADMIN` | `targetPlanVersionId`, `timing`, `reason` | `SubscriptionChangeResponse` | Target version must be `PUBLISHED`, same currency. `Idempotency-Key` required. |
| `POST /api/v1/subscriptions/{subscriptionId}/pause` | Pause `ACTIVE` subscription | `ADMIN`, `CUSTOMER` (self) | `reason` | `SubscriptionResponse` (`status: PAUSED`) | Only valid from `ACTIVE`. Errors: `409`. |
| `POST /api/v1/subscriptions/{subscriptionId}/resume` | Resume `PAUSED` subscription | `ADMIN`, `CUSTOMER` (self) | Optional `effectiveAt` | `SubscriptionResponse` (`status: ACTIVE`) | Only valid from `PAUSED`. Errors: `409`. |
| `POST /api/v1/subscriptions/{subscriptionId}/cancel` | Cancel immediately or at period end | `ADMIN`, `CUSTOMER` (self) | `timing` (`IMMEDIATE | END_OF_PERIOD`), `reason` | `SubscriptionResponse` | Cannot cancel already `CANCELLED`/`EXPIRED`. Errors: `409`. |

### 2.7 Billing Runs & Invoices (`invoicing`)
| Method & URL | Purpose | Roles | Request Fields | Response Fields | Validation / Idempotency / Errors |
|---|---|---|---|---|---|
| `POST /api/v1/billing-runs` | Launch Spring Batch billing run (`DRAFT_ONLY` or `FINALIZE`) | `SUPER_ADMIN`, `ADMIN`, `BILLING_OPERATOR` | `billingPeriodKey`, `cutoffTimestamp`, `runMode`, `customerIds[]` (optional filter) | `BillingRunResponse` (`id`, `status`, `springBatchJobExecId`) | `Idempotency-Key` required; async `202 Accepted`. Errors: `400`, `409`. |
| `POST /api/v1/billing-runs/{runId}/restart` | Restart interrupted/partially failed batch run | `SUPER_ADMIN`, `ADMIN`, `BILLING_OPERATOR` | Path `runId` | `BillingRunResponse` | Rejects if already `COMPLETED`. Errors: `404`, `409`. |
| `GET /api/v1/billing-runs/{runId}` | Monitor partition & customer progress | `ADMIN`, `BILLING_OPERATOR` | Path `runId` | `BillingRunResponse` (`total`, `processed`, `failed`) | Errors: `404`. |
| `GET /api/v1/invoices` | List invoices (filterable by customer, status, period) | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` (forced to self) | Query `customerId`, `status`, `settlementStatus`, `page`, `size`, `sort` | `PagedResponse<InvoiceSummary>` | Standard pagination (`size <= 100`); `CUSTOMER` sees only own rows. |
| `GET /api/v1/invoices/{invoiceId}` | Retrieve complete invoice + line items | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` (self) | Path `invoiceId` | `InvoiceResponse` | Tenant isolation check. Errors: `403`, `404`. |
| `POST /api/v1/invoices/{invoiceId}/finalize` | Finalize a `DRAFT` invoice (applies credits & tax) | `ADMIN`, `BILLING_OPERATOR` | Path `invoiceId` | `InvoiceResponse` (`status: FINALIZED`) | Rejects if already `FINALIZED` (`409`). `Idempotency-Key`. |
| `GET /api/v1/invoices/{invoiceId}/explain` | **1-call full invoice calculation explanation (QA5)** | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` (self) | Path `invoiceId` | `InvoiceExplanationResponse` (tier breakdown, allowances, min commitment, tax formula, event refs) | Single read query (`0` N+1 calls). Errors: `403`, `404`. |
| `POST /api/v1/invoices/{invoiceId}/credit-notes` | Issue immutable credit note for dispute/refund | `ADMIN`, `BILLING_OPERATOR` | `amount`, `includeProportionalTax`, `reason` | `CreditNoteResponse` | `invoice.status == FINALIZED`; cumulative notes `<= grossTotalAmount`; `Idempotency-Key` required. Errors: `400`, `409`, `422`. |
| `POST /api/v1/invoices/{invoiceId}/adjustments` | Create post-finalization manual debit/credit adjustment | `ADMIN`, `BILLING_OPERATOR` | `adjustmentType`, `amount`, `reason` | `InvoiceAdjustmentResponse` | `Idempotency-Key` required. Errors: `400`, `409`, `422`. |

### 2.8 Credits, Payments & Dunning (`payments`)
| Method & URL | Purpose | Roles | Request Fields | Response Fields | Validation / Idempotency / Errors |
|---|---|---|---|---|---|
| `POST /api/v1/customers/{customerId}/credits` | Grant prepaid top-up or manual dispute credit | `ADMIN`, `BILLING_OPERATOR` | `transactionType` (`PREPAID_TOPUP|DISPUTE_CREDIT`), `amount`, `currency`, `reason` | `CreditTransactionResponse` (`balanceAfter`) | `amount > 0`; `currency == customer.defaultCurrency`; `Idempotency-Key` required. Errors: `400`, `409`, `422`. |
| `GET /api/v1/customers/{customerId}/credits` | Retrieve credit account balance & ledger history | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` (self) | Query `page`, `size` | `CreditAccountResponse` + `PagedResponse<CreditTransactionResponse>` | Tenant isolation check. Errors: `403`, `404`. |
| `POST /api/v1/payments/invoices/{invoiceId}/pay` | Manually pay/retry an unpaid invoice | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` (self) | `paymentMethodToken` (optional) | `PaymentResponse` (`status`, `attempts[]`) | Rejects if already `PAID`; `Idempotency-Key` required. Errors: `403`, `404`, `409`. |
| `GET /api/v1/dunning` | Inspect active/past dunning & scheduled Day 1/3/7 retries | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` (self) | Query `customerId`, `state`, `page`, `size` | `PagedResponse<DunningRecordResponse>` | Standard pagination + tenant guard. |

### 2.9 Live Spend, Simulation, Webhooks & Reporting
| Method & URL | Purpose | Roles | Request Fields | Response Fields | Validation / Idempotency / Errors |
|---|---|---|---|---|---|
| `GET /api/v1/customers/{customerId}/live-spend` | Retrieve Redis-cached live usage & estimated charge (<=1m fresh) | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` (self), `API_KEY (live-spend:read)` | Query `subscriptionId` | `LiveSpendResponse` (`estimatedSubtotal`, `estimatedTax`, `estimatedTotal`, `budgetLimit`, `budgetUtilizedPct`, `asOfTimestamp`) | Tenant guard; falls back cleanly to PostgreSQL on Redis miss. |
| `POST /api/v1/simulations/plan-comparison` | Simulate historical usage against candidate plan version (FR10) | `SUPER_ADMIN`, `ADMIN`, `BILLING_OPERATOR` | `customerId`, `subscriptionId`, `billingPeriodId`, `candidatePlanVersionId` | `SimulationComparisonResponse` (`baselineTotal`, `candidateTotal`, `deltaAmount`, `deltaPct`, `lineDiffs[]`) | Read-only dry run; candidate currency must match baseline. Errors: `400`, `404`, `422`. |
| `POST /api/v1/webhooks/endpoints` | Register signed customer webhook URL | `ADMIN`, `CUSTOMER` (self) | `customerId`, `url`, `subscribedEvents[]` | `WebhookEndpointResponse` + `signingSecret` (shown once) | HTTPS/SSRF IP block validation; valid event names (`invoice.finalised`, `payment.failed`, `usage.threshold_reached`). Errors: `400`, `403`, `422`. |
| `GET /api/v1/webhooks/deliveries` | List delivery status & attempt history | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` (self) | Query `customerId`, `status`, `eventType`, `page`, `size` | `PagedResponse<WebhookDeliveryResponse>` | Standard pagination + tenant guard. |
| `POST /api/v1/webhooks/deliveries/{deliveryId}/replay` | Manually replay failed/dead-letter webhook delivery | `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER` (self) | Path `deliveryId` | `WebhookDeliveryResponse` (`status: PENDING`) | Appends new `WebhookAttempt` on existing delivery (`202 Accepted`). Errors: `403`, `404`. |
| `GET /api/v1/reports/summary` | Cross-module revenue, usage, dunning & webhook KPIs | `SUPER_ADMIN`, `ADMIN`, `BILLING_OPERATOR` | Query `from`, `to`, `currency` | `ReportingSummaryResponse` | Read-only aggregate metrics. Errors: `400`, `403`. |
