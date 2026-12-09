# Pricing Engine REST API Reference (Phase 5)

All endpoints enforce JWT Bearer authentication (`@SecurityRequirement(name = "BearerAuth")`), resolve tenant ownership strictly via [CatalogueOrganizationContextResolver.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/application/CatalogueOrganizationContextResolver.java) (`X-Organization-Id`), enforce `1 <= size <= 100` pagination, and emit RFC 9457 Problem Details errors.

## 1. Pricing Plan & Version Endpoints ([PricingPlanController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/api/PricingPlanController.java))

| Method & Route | Permission | Purpose | Key Error Cases |
|---|---|---|---|
| `POST /api/v1/pricing-plans` | `BILLING_MANAGE` | Create organization pricing plan (`BDT` or `USD`) | `400 VALIDATION_FAILED`, `409 PLAN_ALREADY_EXISTS` |
| `GET /api/v1/pricing-plans` | `ORG_READ` | Paginated listing (`currency`, `status`, `page`, `size`) | `400 VALIDATION_FAILED`, `401 AUTHENTICATION_REQUIRED` |
| `GET /api/v1/pricing-plans/{planId}` | `ORG_READ` | Fetch single pricing plan | `404 PLAN_NOT_FOUND` (incl. cross-org) |
| `POST /api/v1/pricing-plans/{planId}/versions` | `BILLING_MANAGE` | Create sequential `DRAFT` version | `404`, `422 INVALID_PRICING_CONFIGURATION`, `422 CURRENCY_MISMATCH` |
| `GET /api/v1/pricing-plans/{planId}/versions` | `ORG_READ` | Paginated version history | `404 PLAN_NOT_FOUND` |
| `GET /api/v1/pricing-plans/{planId}/versions/{versionId}` | `ORG_READ` | Fetch version with components, tiers, allowances, commitments | `404 PLAN_VERSION_NOT_FOUND` |
| `PUT /api/v1/pricing-plans/{planId}/versions/{versionId}` | `BILLING_MANAGE` | Edit `DRAFT` version configuration | `409 PLAN_VERSION_IMMUTABLE` if `PUBLISHED`/`ARCHIVED` |
| `POST /api/v1/pricing-plans/{planId}/versions/{versionId}/validate` | `BILLING_MANAGE` | Validate strategy registration, tiers & currency consistency | `422 INVALID_PRICING_CONFIGURATION`, `422 UNSUPPORTED_CHARGE_TYPE` |
| `POST /api/v1/pricing-plans/{planId}/versions/{versionId}/publish` | `BILLING_MANAGE` | Transition `DRAFT -> PUBLISHED` & enforce immutability | `409 INVALID_STATE_TRANSITION`, `422` if empty/invalid |
| `POST /api/v1/pricing-plans/{planId}/versions/{versionId}/archive` | `BILLING_MANAGE` | Transition `DRAFT` or `PUBLISHED` to `ARCHIVED` | `409 INVALID_STATE_TRANSITION` |

---

## 2. Pricing Calculation & Traceability Endpoints ([PricingCalculationController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/api/PricingCalculationController.java))

| Method & Route | Permission | Purpose | Key Error Cases |
|---|---|---|---|
| `POST /api/v1/pricing/calculations` | `BILLING_MANAGE` | Calculate & persist charges from Phase 4 aggregations (`201 Created`) | `422 USAGE_AGGREGATION_NOT_FOUND`, `422 AGGREGATION_CONTRACT_MISMATCH`, `422 UNSUPPORTED_AGGREGATION_QUANTITY`, `422 CURRENCY_MISMATCH`, `422 QUANTITY_INVALID` |
| `GET /api/v1/pricing/calculations` | `ORG_READ` | List persisted calculations (`customerId`, `pricingPlanVersionId`, `page`, `size`) | `400 VALIDATION_FAILED`, `401` |
| `GET /api/v1/pricing/calculations/{calculationId}` | `ORG_READ` | Fetch summary pricing calculation header | `404 PRICING_CALCULATION_NOT_FOUND` |
| `GET /api/v1/pricing/calculations/{calculationId}/trace` | `ORG_READ` | Single-call breakdown of lines, allowances, tiers, commitments, pre-rounding & final totals | `404 PRICING_CALCULATION_NOT_FOUND` |
