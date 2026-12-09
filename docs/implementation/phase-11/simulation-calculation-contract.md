# Phase 11 — Simulation Calculation Contract

## Delegated Dry-Run Invocation
`PricingSimulationService` reuses Phase 5 pricing strategies without duplicating any tier, package, allowance, or commitment logic by invoking:
- `PricingEngineApi.evaluateDryRun(organizationId, CalculatePricingRequest, properties.allowDraftAlternativeVersions())`
- `CalculatePricingRequest` explicitly passes `aggregationIdsByMetricId` resolved during read-only Phase 4 lookup so calculation trace binds to exact verified `usage_aggregations.id` rows.

## Candidate Plan Version Validation
1. Must exist inside caller's organization (`404 PLAN_VERSION_NOT_FOUND` otherwise).
2. If `alternativePricingPlanId` is supplied, it must match `altVersion.pricingPlanId()` (`422 CANDIDATE_PLAN_MISMATCH`).
3. Version status must be `PUBLISHED` or `ARCHIVED` unless `meterflow.simulation.allow-draft-alternative-versions=true` (`422 CANDIDATE_VERSION_NOT_IMMUTABLE`).
4. Currency must strictly match baseline currency (`BDT` == `BDT` or `USD` == `USD`; cross-currency FX conversion forbidden -> `422 CURRENCY_MISMATCH`).

## Tax Estimation Contract (`TaxEstimationApi`)
- When `includeTaxComparison != false` and an invoice baseline exists without proration/discount distortion or `INCLUSIVE` tax rules, maps each `PricingCalculationLineResponse` + plan minimum commitment top-up into `TaxableLineInput` and calls `TaxEstimationApi.estimateTax(orgId, taxRefTimestamp, currency, taxableInputs)`.
- Uses `invoice.issueDate()` (fallback `periodEnd`) as the effective-dated lookup timestamp so historical VAT/tax rules apply consistently without touching finalized tax rows.
