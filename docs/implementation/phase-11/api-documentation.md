# Phase 11 — REST API Documentation

All Phase 11 endpoints require Bearer JWT authentication, resolve tenant context strictly from authenticated principal + `X-Organization-Id` (`OrganizationAccessApi`), return RFC 9457 Problem Details (`application/problem+json`) on failure, and use `PagedResponse` (`max size = 100`).

## A. Webhook Endpoint Management (`/api/v1/customer/webhook-endpoints`)
Requires `OrganizationPermission.API_INTEGRATION_MANAGE` (`OWNER` / `DEVELOPER`) for mutations; `ORG_READ` for GETs.
- `POST /api/v1/customer/webhook-endpoints` (`201 Created`): Validates HTTPS & SSRF guard, creates encrypted `ACTIVE` secret (`v1`), returns plaintext `signingSecret` **once**.
- `GET /api/v1/customer/webhook-endpoints?customerId=&active=&page=0&size=20` (`200 OK`): Paginated summary list omitting raw secrets (`activeSecretPrefix` only).
- `GET /api/v1/customer/webhook-endpoints/{endpointId}` (`200 OK`): Endpoint summary without secret.
- `PATCH /api/v1/customer/webhook-endpoints/{endpointId}` (`200 OK`): Updates URL (SSRF checked), description, `subscribedEvents`, or `active` flag (deactivation cancels queued `PENDING`/`RETRY_SCHEDULED` deliveries).
- `DELETE /api/v1/customer/webhook-endpoints/{endpointId}` (`200 OK`): Safe deactivation preserving delivery audit trail.
- `POST /api/v1/customer/webhook-endpoints/{endpointId}/rotate-secret` (`200 OK`): Issues new `ACTIVE` secret returned **once**; previous secret moves to `GRACE` (`graceHours`, max `168`) or `REVOKED` (`revokePreviousImmediately=true`).

## B. Webhook Delivery & Manual Replay (`/api/v1/customer/webhook-deliveries`)
- `GET /api/v1/customer/webhook-deliveries?endpointId=&status=&eventType=&page=0&size=20` (`200 OK`, `ORG_READ`).
- `GET /api/v1/customer/webhook-deliveries/{deliveryId}` (`200 OK`, `ORG_READ`): Full delivery, immutable `rawPayload`, `attempts[]`, and `replays[]`.
- `GET /api/v1/customer/webhook-deliveries/{deliveryId}/attempts` (`200 OK`, `ORG_READ`): Paginated immutable delivery attempts.
- `POST /api/v1/customer/webhook-deliveries/{deliveryId}/replay` (`200 OK`, `API_INTEGRATION_MANAGE`): Requires non-blank audit `reason` (`<= 500` chars); supports optional `Idempotency-Key` header (`409 IDEMPOTENCY_CONFLICT` on mismatch).
- `POST /api/v1/customer/webhook-deliveries/dispatch-due` (`200 OK`, `API_INTEGRATION_MANAGE`): Bounded immediate dispatch trigger for due deliveries in caller's organization.

## C. Pricing Plan Simulator (`/api/v1/admin/pricing-simulations`)
Requires `OrganizationPermission.BILLING_MANAGE` (`OWNER` / `BILLING_ADMIN`).
- `POST /api/v1/admin/pricing-simulations` (`201 Created`): Accepts `originalInvoiceId` / `subscriptionPeriodId` / `(customerId, windowStart, windowEnd)`, required `alternativePricingPlanVersionId`, optional `includeTaxComparison` & `notes`. Returns complete financial summary, line comparisons, and rule explanations.
- `GET /api/v1/admin/pricing-simulations?customerId=&originalInvoiceId=&alternativePricingPlanVersionId=&status=&page=0&size=20` (`200 OK`).
- `GET /api/v1/admin/pricing-simulations/{simulationId}` (`200 OK`).
- `POST /api/v1/admin/pricing-simulations/{simulationId}/rerun?notes=` (`201 Created`): Re-runs existing baseline + candidate inputs into a new immutable child simulation record (`parentSimulationId = simulationId`).
