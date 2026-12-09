# Subscription REST API Reference (Phase 6)

All endpoints reside in [SubscriptionController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/api/SubscriptionController.java), require JWT Bearer authentication (`@SecurityRequirement(name = "BearerAuth")`), resolve tenant ownership strictly via [SubscriptionOrganizationContextResolver.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/application/SubscriptionOrganizationContextResolver.java) (`X-Organization-Id`), enforce `1 <= size <= 100` pagination, and return RFC 9457 Problem Details errors.

| Method & Path | Required Permission | Headers | Request DTO / Query Params | Success Response & Status | Key Error Cases |
|---|---|---|---|---|---|
| `POST /api/v1/subscriptions` | `BILLING_MANAGE` | `X-Organization-Id` (opt), `Idempotency-Key` (opt) | `CreateSubscriptionRequest` | `201 SubscriptionResponse` | `400 VALIDATION_FAILED`, `403`, `404 PLAN_VERSION_NOT_FOUND`, `409 SUBSCRIPTION_ALREADY_EXISTS`, `409 IDEMPOTENCY_CONFLICT`, `422 PLAN_VERSION_NOT_ELIGIBLE`, `422 CURRENCY_MISMATCH`, `422 INVALID_TRIAL_CONFIGURATION` |
| `PUT /api/v1/subscriptions/trial-configurations` | `BILLING_MANAGE` | `X-Organization-Id` (opt) | `CreateTrialConfigurationRequest` | `200 TrialConfigurationResponse` | `400`, `403`, `404`, `422 PLAN_VERSION_NOT_ELIGIBLE` |
| `GET /api/v1/subscriptions` | `ORG_READ` | `X-Organization-Id` (opt) | `customerId`, `status`, `page`, `size` | `200 PagedResponse<SubscriptionResponse>` | `400 VALIDATION_FAILED`, `401`, `403` |
| `GET /api/v1/subscriptions/{subscriptionId}` | `ORG_READ` | `X-Organization-Id` (opt) | Path `subscriptionId` | `200 SubscriptionResponse` | `404 SUBSCRIPTION_NOT_FOUND` (incl. cross-org) |
| `GET /api/v1/subscriptions/{subscriptionId}/periods` | `ORG_READ` | `X-Organization-Id` (opt) | Path `subscriptionId` | `200 List<SubscriptionPeriodResponse>` | `404 SUBSCRIPTION_NOT_FOUND` |
| `GET /api/v1/subscriptions/{subscriptionId}/history` | `ORG_READ` | `X-Organization-Id` (opt) | `page`, `size` | `200 PagedResponse<SubscriptionHistoryResponse>` | `400`, `404 SUBSCRIPTION_NOT_FOUND` |
| `GET /api/v1/subscriptions/{subscriptionId}/prorations` | `ORG_READ` | `X-Organization-Id` (opt) | `page`, `size` | `200 PagedResponse<ProrationAdjustmentResponse>` | `400`, `404 SUBSCRIPTION_NOT_FOUND` |
| `POST /api/v1/subscriptions/{subscriptionId}/activate` | `BILLING_MANAGE` | `X-Organization-Id` (opt) | None | `200 SubscriptionResponse` | `403`, `404`, `409 INVALID_STATE_TRANSITION`, `422 PLAN_VERSION_NOT_ELIGIBLE` |
| `POST /api/v1/subscriptions/{subscriptionId}/start-trial` | `BILLING_MANAGE` | `X-Organization-Id` (opt) | `TrialConfigRequest` (opt) | `200 SubscriptionResponse` | `403`, `404`, `409 INVALID_STATE_TRANSITION`, `422 INVALID_TRIAL_CONFIGURATION` |
| `POST /api/v1/subscriptions/{subscriptionId}/changes` | `BILLING_MANAGE` | `X-Organization-Id` (opt), `Idempotency-Key` (opt) | `SubscriptionChangeRequest` | `200 SubscriptionChangeResponse` | `400`, `403`, `404`, `409 INVALID_STATE_TRANSITION`, `409 DUPLICATE_SUBSCRIPTION_CHANGE`, `409 IDEMPOTENCY_CONFLICT`, `422 UNSUPPORTED_BILLING_CYCLE`, `422 INVALID_SUBSCRIPTION_CHANGE`, `422 CURRENCY_MISMATCH` |
| `GET /api/v1/subscriptions/{subscriptionId}/changes` | `ORG_READ` | `X-Organization-Id` (opt) | `page`, `size` | `200 PagedResponse<SubscriptionChangeResponse>` | `400`, `404 SUBSCRIPTION_NOT_FOUND` |
| `DELETE /api/v1/subscriptions/{subscriptionId}/changes/{changeId}` | `BILLING_MANAGE` | `X-Organization-Id` (opt) | Path `changeId` | `200 SubscriptionChangeResponse` | `403`, `404 SUBSCRIPTION_CHANGE_NOT_FOUND`, `409 INVALID_STATE_TRANSITION` |
| `POST /api/v1/subscriptions/{subscriptionId}/pause` | `BILLING_MANAGE` | `X-Organization-Id` (opt), `Idempotency-Key` (opt) | `PauseSubscriptionRequest` (opt) | `200 SubscriptionResponse` | `403`, `404`, `409 INVALID_STATE_TRANSITION`, `409 IDEMPOTENCY_CONFLICT` |
| `POST /api/v1/subscriptions/{subscriptionId}/resume` | `BILLING_MANAGE` | `X-Organization-Id` (opt), `Idempotency-Key` (opt) | None | `200 SubscriptionResponse` | `403`, `404`, `409 INVALID_STATE_TRANSITION`, `409 IDEMPOTENCY_CONFLICT` |
| `POST /api/v1/subscriptions/{subscriptionId}/cancel` | `BILLING_MANAGE` | `X-Organization-Id` (opt), `Idempotency-Key` (opt) | `CancelSubscriptionRequest` | `200 SubscriptionResponse` | `400`, `403`, `404`, `409 INVALID_STATE_TRANSITION`, `409 IDEMPOTENCY_CONFLICT` |

---

## Cross-Module Java Query SPI ([SubscriptionQueryApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/subscription/api/SubscriptionQueryApi.java))

- `findSubscription(UUID organizationId, UUID subscriptionId)` -> `Optional<SubscriptionResponse>`
- `findOpenPeriod(UUID organizationId, UUID subscriptionId)` -> `Optional<SubscriptionPeriodResponse>`
- `findPeriod(UUID organizationId, UUID periodId)` -> `Optional<SubscriptionPeriodResponse>`
- `findProrationAdjustments(UUID organizationId, UUID subscriptionId)` -> `List<ProrationAdjustmentResponse>`
