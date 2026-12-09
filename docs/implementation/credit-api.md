# Credits, Credit Notes, Disputes & Late Adjustments API Reference (Phase 8)

All endpoints require JWT Bearer authentication (`@SecurityRequirement(name = "BearerAuth")`), resolve organization membership server-side (`X-Organization-Id`), enforce `1 <= size <= 100` pagination, support `Idempotency-Key` on financial mutations, and return RFC 9457 Problem Details on error.

## 1. Credit Accounts, Grants, Applications & Expirations

| Endpoint | Permission | Purpose |
|---|---|---|
| `GET /api/v1/customers/{customerId}/credits` | `ORG_READ` | Retrieve customer currency-scoped credit accounts |
| `GET /api/v1/customers/{customerId}/credits/ledger` | `ORG_READ` | Paginated append-only credit ledger (`currency`, `transactionType`) |
| `GET /api/v1/customers/{customerId}/credits/grants` | `ORG_READ` | Paginated credit grants & confirmed funding records |
| `POST /api/v1/customers/{customerId}/credits/grants` | `BILLING_MANAGE` | Issue grant or externally confirmed funding (`fundingConfirmed=true`) |
| `POST /api/v1/customers/{customerId}/credits/adjustments` | `BILLING_MANAGE` | Administrative `INCREASE`/`DECREASE` balance adjustment |
| `POST /api/v1/customers/{customerId}/credits/status` | `BILLING_MANAGE` | Transition account `ACTIVE` / `FROZEN` / `CLOSED` |
| `POST /api/v1/customers/{customerId}/credits/reconcile` | `BILLING_MANAGE` | Replay ledger and verify exact projected balance match |
| `GET /api/v1/credit-grants/{grantId}` | `ORG_READ` | Retrieve single grant details |
| `POST /api/v1/credit-grants/{grantId}/reverse` | `BILLING_MANAGE` | Compensating reversal of unused grant balance |
| `POST /api/v1/credits/expirations/run` | `BILLING_MANAGE` | Bounded batch expiration execution |
| `POST /api/v1/invoices/{invoiceId}/credits/apply` | `BILLING_MANAGE` | Atomic FEFO credit application to a finalized invoice |
| `GET /api/v1/invoices/{invoiceId}/credits` | `ORG_READ` | Retrieve invoice credit summary, applications, and credit notes |
| `POST /api/v1/credit-applications/{applicationId}/reverse` | `BILLING_MANAGE` | Compensating reversal of applied credit |

---

## 2. Credit Notes & Refund Records

| Endpoint | Permission | Purpose |
|---|---|---|
| `POST /api/v1/invoices/{invoiceId}/credit-notes` | `BILLING_MANAGE` | Create `DRAFT`/`PENDING_APPROVAL` credit note |
| `GET /api/v1/credit-notes` & `GET /api/v1/credit-notes/{creditNoteId}` | `ORG_READ` | Query credit notes and line breakdowns |
| `POST /api/v1/credit-notes/{creditNoteId}/{submit\|approve\|finalize\|void}` | `BILLING_MANAGE` | Multi-step credit note lifecycle transitions |
| `POST /api/v1/credit-notes/{creditNoteId}/reverse` | `BILLING_MANAGE` | Compensating reversal of finalized credit note |
| `POST /api/v1/credit-notes/{creditNoteId}/refund-records` | `BILLING_MANAGE` | Record Phase 10-ready refund obligation (`REFUND_ELIGIBLE` only) |

---

## 3. Disputes, Correction Requests & Late-Event Adjustments

| Endpoint | Permission | Purpose |
|---|---|---|
| `POST /api/v1/invoices/{invoiceId}/disputes` | `ORG_READ` | Customer or admin opens dispute on finalized invoice |
| `GET /api/v1/disputes`, `GET /{disputeId}`, `GET /{disputeId}/history` | `ORG_READ` | Paginated disputes & immutable audit trail |
| `POST /api/v1/disputes/{disputeId}/respond` | `ORG_READ` | Submit requested evidence (`NEEDS_INFORMATION -> UNDER_REVIEW`) |
| `POST /api/v1/disputes/{disputeId}/{review\|request-info\|resolve\|reject\|close}` | `BILLING_MANAGE` | Administrative dispute review & resolution |
| `POST /api/v1/correction-requests` & `POST /correction-requests/{id}/{approve\|reject\|execute}` | `BILLING_MANAGE` | Exclusive-scope correction creation, approval & execution |
| `GET /api/v1/correction-requests`, `GET /{requestId}` | `ORG_READ` | Inspect correction requests & approval log |
| `POST /api/v1/late-event-adjustments/evaluate` & `POST /{id}/settle` | `BILLING_MANAGE` | Detect & settle 72h late-event adjustments under historical pricing |
| `GET /api/v1/late-event-adjustments` | `ORG_READ` | List late-event adjustments |
