# Pricing Calculation Traceability (Phase 5)

Implemented across [ChargeExplanationVisitor.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/ChargeExplanationVisitor.java), [PricingPlanVersionStore.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/infrastructure/PricingPlanVersionStore.java), and [PricingCalculationService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/application/PricingCalculationService.java).

## 1. Stored Snapshot Model

Every calculation execution persists an immutable record across three relational tables in [V5__init_pricing_engine.sql](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/db/migration/V5__init_pricing_engine.sql):

1. `pricing_calculations`: Tenant & customer identity, plan/version snapshots (`plan_code_snapshot`, `plan_name_snapshot`, `plan_version_number_snapshot`), `[window_start, window_end)` granularity, subtotal before commitment, minimum commitment, top-up amount, `pre_rounding_total`, `final_total_amount`, `currency`, `rounding_mode`, and structured JSONB `trace_summary`.
2. `pricing_calculation_lines`: Per-component `metric_id`, `metric_code`, Phase 4 `aggregation_id` + `aggregation_revision`, `original_quantity`, `free_allowance_quantity`, `consumed_allowance_quantity`, `billable_quantity`, `unit_price`, package parameters (`package_size`, `package_rounding_policy`, `packages_charged`), commitment amounts, `pre_rounding_amount`, `final_amount`, and component `trace_payload`.
3. `pricing_calculation_tier_allocations`: Ordered `tier_index`, `[lower_bound, upper_bound)`, `unit_price`, `flat_fee`, `allocated_quantity`, `tier_amount`, and `selected` indicator.

Because plan metadata, quantities, allowances, tiers, and pre-rounding values are captured immutably at calculation time, subsequent draft/new plan versions never alter historical calculation traces.

---

## 2. Single-Call Breakdown Retrieval (`GET /api/v1/pricing/calculations/{calculationId}/trace`)

[PricingCalculationTraceResponse.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/api/PricingCalculationTraceResponse.java) reconstructs the entire mathematical audit in one API call (`3` fixed indexed DB queries, zero N+1 queries) while strictly enforcing organization isolation (`404` across tenant boundaries).
