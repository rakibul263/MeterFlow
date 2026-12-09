# Pricing Engine Architecture & Design (Phase 5)

## 1. Domain Boundary & Alignment with Phase 0

Per the existing MeterFlow Spring Modulith baseline ([ModularityTests.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/ModularityTests.java)), Phase 5 implements the **Configurable Pricing Engine** inside the designated **`catalogue`** module (`com.meterflow.catalogue`, display name `"Catalogue and Pricing"`).

### Dependency Graph Alignment

- Phase 0's `module-dependencies.md` initially assumed `catalogue -> shared` before organization multi-tenancy (`customer::api`) and standalone Phase 5 aggregation-contract integration (`metering::api`) were finalized.
- In Phase 5, `catalogue` declares `allowedDependencies = {"shared::api", "shared::domain", "shared::exception", "customer::api", "metering::api"}` in [package-info.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/package-info.java).
- The dependency DAG remains **100% acyclic**: neither `shared`, `customer`, nor `metering` depends on `catalogue`, and downstream modules (`subscription`, `invoicing`, `simulation`, `reporting`) remain strictly above `catalogue`.
- Inside `com.meterflow.catalogue.domain`, domain calculations have zero dependencies on Spring Web/MVC, Servlet APIs, JPA (`jakarta.persistence.*`), Spring Data repositories, or `catalogue.infrastructure` (verified by [ArchitectureRulesTest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/ArchitectureRulesTest.java)).

```mermaid
flowchart TB
    CTRL["PricingPlanController & PricingCalculationController (api)"]
    CAT_SVC["PricingCatalogueService (application)"]
    CALC_SVC["PricingCalculationService (application)"]
    ADAPTER["AggregationUsageAdapter (infrastructure)"]
    ENGINE["PricingCalculationEngine (domain)"]
    COMPOSITE["PlanChargeComposite & ChargeExplanationVisitor (domain)"]
    REGISTRY["ChargeCalculatorRegistry (domain)"]
    STRAT["6 Built-in + Custom ChargeCalculator Beans"]
    STORE["PricingPlanVersionStore & Redis Cache (infrastructure)"]
    MET["metering::api (UsageAggregationQueryApi, MetricCatalogueApi)"]
    CUST["customer::api (OrganizationAccessApi)"]

    CTRL --> CAT_SVC
    CTRL --> CALC_SVC
    CAT_SVC --> CUST
    CAT_SVC --> ADAPTER
    CAT_SVC --> STORE
    CALC_SVC --> CUST
    CALC_SVC --> ADAPTER
    CALC_SVC --> ENGINE
    CALC_SVC --> STORE
    ADAPTER --> MET
    ENGINE --> REGISTRY
    ENGINE --> COMPOSITE
    COMPOSITE --> REGISTRY
    REGISTRY --> STRAT
```

---

## 2. Core Domain Concepts & Immutable Versioning

- **Logical Plan ([PricingPlanEntity.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/infrastructure/persistence/PricingPlanEntity.java))**: Tenant-owned catalog product (`organizationId`, unique per-org `code`, `name`, immutable `currency` in `{BDT, USD}`, `ACTIVE | ARCHIVED`).
- **Plan Version ([PricingPlanVersionModel.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/PricingPlanVersionModel.java))**: Immutable once `PUBLISHED` (`DRAFT -> PUBLISHED -> ARCHIVED`). Updating a `PUBLISHED` or `ARCHIVED` version is rejected with `409 PLAN_VERSION_IMMUTABLE`; revisions create new numbered `DRAFT` versions.
- **Pricing Components & Spec Value Objects ([PricingComponentModel.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/PricingComponentModel.java))**: Ordered charge rules binding optional `metricId`/`metricCode`, scalar/custom `ChargeConfigurationSpec`, `TierSpec` bands, `FreeAllowanceSpec`, and `MinimumCommitmentSpec`.

---

## 3. Calculation Pipeline Stages

1. Resolve and authorize tenant ownership via [CatalogueOrganizationContextResolver.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/application/CatalogueOrganizationContextResolver.java).
2. Validate UTC half-open [PricingPeriod.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/api/PricingPeriod.java) (`[windowStart, windowEnd)`).
3. Load published [PricingPlanVersionModel.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/PricingPlanVersionModel.java) via [PricingPlanVersionStore.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/infrastructure/PricingPlanVersionStore.java) (N+1-free batch queries + fail-open Redis cache for `PUBLISHED` versions).
4. Validate currency compatibility (`BDT` vs `USD`, no implicit FX conversion).
5. Resolve Phase 4 pre-aggregated quantities via [AggregationUsageAdapter.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/infrastructure/AggregationUsageAdapter.java) (never querying raw Phase 3 `usage_events`).
6. Execute pure domain [PricingCalculationEngine.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/PricingCalculationEngine.java):
   - Deduct configured `FreeAllowance` once prior to charge math.
   - Dispatch strategy via `ChargeCalculatorRegistry` (`AbstractChargeCalculator` computes in `DECIMAL128`, rounds once via `HALF_EVEN`).
   - Apply optional `COMPONENT_LEVEL` commitment top-up.
   - Sum rounded lines in [PlanChargeComposite.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/PlanChargeComposite.java) and enforce optional `PLAN_LEVEL` minimum commitment.
   - Collect full trace via [ChargeExplanationVisitor.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/ChargeExplanationVisitor.java).
7. Persist immutable calculation header, lines, and tier allocations to PostgreSQL.
