# MeterFlow — Comprehensive Technical Defence Viva Question Bank (`85` Q&As)

Structured across **10 thematic sections (Q1–Q85)** covering all project topics: Modular Monolith, PostgreSQL & Triggers, Ingestion & Idempotency, Aggregation & Late Events, Pricing Engine & Precision, Subscriptions & Proration, Spring Batch Billing, Credits & Immutability, Live Spend & Redis, Payments & Dunning, Webhooks & Simulator, Phase 12 UI & CSRF, Testing/QA Honesty, and Engineering Governance.

---

## Section A — Architecture & Modular Monolith (Q1–Q9)

**Q1. Why choose a Spring Modulith Modular Monolith instead of microservices?**
- **Short Answer:** ACID financial consistency across invoices/ledgers without 2PC, `O(1)` in-JVM pricing calls during batch billing, and fitting within the 8 GB laptop memory budget (`~3.3 GiB` container limit).
- **Technical Explanation:** Finalizing an invoice, applying prepaid credits, and writing an outbox event require strict atomicity in PostgreSQL. Microservices introduce saga compensation complexity and HTTP serialization latency per customer (`10,000` calls). Spring Modulith enforces boundaries statically without network overhead.
- **Modules/Classes:** `MeterFlowApplication`, `ModularityTests`, `ArchitectureRulesTest`.
- **Follow-Up:** Which module would you extract first under extreme scale? *(Telemetry ingestion workers reading/writing `metering` `usage_events` + `outbox_events`.)*

**Q2. How many modules exist in MeterFlow and how are boundaries enforced mechanically?**
- **Short Answer:** 14 verified acyclic modules enforced at build time by Spring Modulith (`ApplicationModules.verify()`) and 24 ArchUnit assertions.
- **Technical Explanation:** `ModularityTests` checks named module interfaces (`*.api`) and fails the Maven build if internal packages (`*.domain`, `*.infrastructure`) are imported across module boundaries or cycles exist.
- **Modules/Classes:** `ModularityTests`, `ArchitectureRulesTest`.
- **Follow-Up:** Why must `shared` have zero outbound business dependencies? *(To stay a stable kernel usable by every module without inducing cycles.)*

**Q3. Why did the implemented system grow from 9 planned Phase 0 packages to 14 modules?**
- **Short Answer:** Distinct financial bounded contexts (`credits`, `livespend`, `payments`, `webhook`, `simulation`, `reporting`) warranted isolated lifecycles and clean dependency DAGs.
- **Technical Explanation:** Separating `credits` from `invoicing` and `livespend` from `catalogue` prevented bloated super-modules while letting reporting aggregate read views cleanly at the top of the DAG.
- **Modules/Classes:** `credits`, `livespend`, `payments`, `webhook`, `simulation`, `reporting`.
- **Follow-Up:** Does `reporting` violate clean layers by depending on all modules? *(No, `reporting` is an explicit read/UI facade sitting strictly at the top of an acyclic DAG; nothing depends back on `reporting`.)*

**Q4. How are cross-module workflows triggered without circular dependencies?**
- **Short Answer:** Inbound synchronous queries use `*.api` facade interfaces; asynchronous side effects use Spring Modulith `@ApplicationModuleListener` backed by PostgreSQL `event_publication`.
- **Technical Explanation:** `invoicing` emits `InvoiceFinalizedEvent` and never imports `webhook` or `payments`; those downstream modules subscribe asynchronously, eliminating reverse compile-time edges.
- **Modules/Classes:** `InvoiceFinalizedEvent`, `BudgetThresholdNotificationListener`, `PaymentAndDunningNotificationListener`.
- **Follow-Up:** What happens if a listener crashes? *(Spring Modulith retains incomplete rows in `event_publication` for reliable retry.)*

**Q5. Why keep PostgreSQL as the single financial source of truth instead of using Redis for live balances?**
- **Short Answer:** Redis eviction or restart must never corrupt money, invoices, duplicate checks, or budget alert deduplication.
- **Technical Explanation:** Redis only caches short-lived live-spend snapshots (`PT60S`) and auth rate-limit/metric read caches (`ADR-002`, `ADR-006`). All authoritative balances, unique constraints, and outbox rows commit transactionally in PostgreSQL.
- **Modules/Classes:** `LiveSpendCacheService`, `JdbcUsageEventStore`, `CreditAccountAndGrantService`.
- **Follow-Up:** What happens when `METERFLOW_REDIS_ENABLED=false`? *(Live spend falls back seamlessly to PostgreSQL `usage_aggregations`.)*

**Q6. What architectural rule prevents Spring Field Injection and floating-point drift?**
- **Short Answer:** `ArchitectureRulesTest#noFieldInjectionAllowed` and `#noFloatingPointPrimitivesInBusinessPackages`.
- **Technical Explanation:** Constructor injection guarantees immutable dependencies and testability without reflection hacks, while ArchUnit statically scans every bytecode class outside `shared` and fails if any `double`/`float` field appears.
- **Modules/Classes:** `ArchitectureRulesTest`.
- **Follow-Up:** Why exclude `shared` cleanly from the float ban? *(Allows framework utility interop if ever required, while keeping domain `Money` strictly `BigDecimal`.)*

**Q7. Why use two outbox mechanisms (`outbox_events` and `event_publication`)?**
- **Short Answer:** High-throughput batch ingestion writes lightweight chunk envelopes (`outbox_events`), while low-volume lifecycle domain events (`InvoiceFinalizedEvent`) leverage Spring Modulith's typed `event_publication` table.
- **Technical Explanation:** Writing 1,000 Spring Modulith serialized events per ingestion HTTP request adds overhead; writing one compact `outbox_events` chunk row keeps batch ingestion in single-digit milliseconds (`ADR-003`).
- **Modules/Classes:** `JdbcOutboxService`, `UsageOutboxScheduler`, `event_publication` (`V1`, `V3`).
- **Follow-Up:** How do multiple worker threads avoid double-claiming an `outbox_events` row? *(`SELECT ... FOR UPDATE SKIP LOCKED`.)*

**Q8. How does MeterFlow fit inside an 8 GB developer laptop container budget?**
- **Short Answer:** `compose.yaml` caps total runtime memory across 3 containers to ~3.3 GiB (`postgres` 1024m, `redis` 256m, `meterflow-app` 2048m with `-Xmx1280m`).
- **Technical Explanation:** Partitioned Spring Batch (`chunk=50`), JDBC `UNNEST` ingestion, zero heavy brokers (no Kafka/JVM zoo), and bounded Hikari pools keep memory predictable alongside the host IDE.
- **Modules/Classes:** `compose.yaml`, `.env.example`, `application.yml`.
- **Follow-Up:** Did Docker limits still bottleneck full Phase 13 benchmarks? *(Yes—the local VM had only `~1.7 GiB` Docker allocation and 3 CPUs, deferring live 2k EPS & 1M PG stress runs.)*

**Q9. How does `MeterFlow` handle errors consistently across REST controllers?**
- **Short Answer:** Every exception routes through `GlobalExceptionHandler` + `ProblemDetailFactory` returning RFC 9457 `application/problem+json`.
- **Technical Explanation:** Includes stable machine error codes, human detail, validation field errors, and request `correlationId` (`CorrelationIdFilter`), while browser routes use `UiMvcExceptionHandler`.
- **Modules/Classes:** `GlobalExceptionHandler`, `ProblemDetailFactory`, `UiMvcExceptionHandler`.
- **Follow-Up:** What HTTP status distinguishes batch partial failure vs structural batch rejection? *(`207 Multi-Status` vs `400`/`422`.)*

---

## Section B — Identity, Multi-Tenancy & Security (Q10–Q17)

**Q10. How are internal platform operators distinguished from SaaS organization members?**
- **Short Answer:** Separate `PlatformRole` privileges (`PlatformOrganizationController`, `PlatformMockPaymentController`) vs tenant-scoped `OrganizationRole` memberships (`organization_memberships`).
- **Technical Explanation:** Prevents conflating global operations rights with tenant billing roles (`OWNER`, `ADMIN`, `BILLING_ADMIN`, `FINANCE`, `DEVELOPER`, `VIEWER`).
- **Modules/Classes:** `PlatformRole`, `OrganizationRole`, `OrganizationPermissionPolicy`.
- **Follow-Up:** Can a user belong to multiple organizations? *(Yes, modeled cleanly via unique `(organization_id, user_id)` in `organization_memberships`.)*

**Q11. How does dual-channel authentication in `SecurityConfig` work without JWT/Cookie clashes?**
- **Short Answer:** `/api/v1/**` enforces stateless Bearer JWT returning JSON `401`/`403`; `/admin/**` and `/portal/**` use stateful `METERFLOW_SESSION` cookies protected by CSRF tokens.
- **Technical Explanation:** Commit `8f99a9a` fixed `CsrfConfigurer` and `InvalidSessionStrategy` semantics so REST clients receive proper `401` JSON RFC 9457 errors while browsers redirect to `/login` or `/session-expired`.
- **Modules/Classes:** `SecurityConfig`, `JwtAuthenticationFilter`, `RestAuthenticationEntryPoint`.
- **Follow-Up:** How are cookies hardened against XSS/CSRF? *(`HttpOnly=true`, `SameSite=Lax`, and Spring Security 7 XOR/SPA CSRF token checks.)*

**Q12. How do you prevent Insecure Direct Object Reference (IDOR) across tenants?**
- **Short Answer:** Every service resolves `organizationId` from the authenticated `CurrentActorAccessor` and authorizes membership explicitly through `OrganizationAccessApi`.
- **Technical Explanation:** Client path variables (`invoiceId`, `subscriptionId`, `customerId`, `X-Organization-Id`) are queried with strict `organization_id = actorOrgId` filters; cross-tenant probes return access-denied or not-found safely.
- **Modules/Classes:** `CurrentActorAccessor`, `OrganizationAccessApi`, `OrganizationPermissionPolicy`.
- **Follow-Up:** Is RBAC verified in tests? *(Yes—`Phase2IdentityAndTenantIT`, `AuthAndSecuritySliceTest`, `Phase12UiSecurityAndControllerTest`.)*

**Q13. How does refresh token rotation detect token theft?**
- **Short Answer:** Refresh tokens rotate on use via SHA-256 hashes in `refresh_tokens`; replaying a previously consumed token revokes the entire token family.
- **Technical Explanation:** `TokenFamilyRevocationService` marks the compromised family invalid immediately, forcing re-authentication cleanly.
- **Modules/Classes:** `TokenFamilyRevocationService`, `AuthService`, `V2__init_identity_and_customer.sql`.
- **Follow-Up:** Are plaintext JWT secrets committed anywhere? *(No; `application-prod.yml` requires injected `METERFLOW_JWT_SECRET` and `ProdSecurityProfileIT` fails fast if misconfigured.)*

**Q14. Why does `ProdSecurityProfileIT` exist?**
- **Short Answer:** To verify fail-closed startup and runtime hardening under `prod` profile constraints.
- **Technical Explanation:** Ensures Swagger UI is disabled (`springdoc.swagger-ui.enabled=false`), wildcard CORS is disallowed, and missing mandatory secrets prevent boot.
- **Modules/Classes:** `ProdSecurityProfileIT`, `application-prod.yml`, `MeterFlowSecurityProperties`.
- **Follow-Up:** Why hide Swagger in prod? *(Reduces API surface enumeration by unauthenticated attackers.)*

**Q15. How are user passwords and brute-force logins mitigated?**
- **Short Answer:** Passwords use BCrypt (`PasswordPolicyValidator`), and login/auth attempts throttle through Redis/in-memory `AuthRateLimiter`.
- **Technical Explanation:** Prevents credential stuffing while returning structured rate-limit RFC 9457 responses (`RateLimitExceededException`).
- **Modules/Classes:** `PasswordPolicyValidator`, `AuthRateLimiter`, `RateLimitExceededException`.
- **Follow-Up:** Where are security audit events stored? *(In PostgreSQL `audit_logs` via `AuditRecorder`.)*

**Q16. Why are machine M2M `api_keys` absent despite appearing in Phase 0 ERD?**
- **Short Answer:** Phase 2 prioritized JWT Bearer authentication + refresh rotation across REST/UI clients; dedicated opaque M2M API keys remain an explicit Phase 14 documented limitation/roadmap item.
- **Technical Explanation:** Rather than claiming an unimplemented table exists, both `MeterFlow-Final-Project-Report.md` and `limitations-and-future-work.md` flag this divergence candidly.
- **Modules/Classes:** `identity`, `limitations-and-future-work.md`.
- **Follow-Up:** How do telemetry SDKs authenticate today? *(Via service account credentials obtaining short-lived JWT Bearer tokens.)*

**Q17. Has MeterFlow undergone a formal external penetration test?**
- **Short Answer:** No—automated unit/slice/IT security checks verify controls locally, but formal third-party penetration testing and compliance certifications remain out of scope.
- **Technical Explanation:** Explicitly stated in `security-and-reliability.md` to uphold academic and technical transparency.
- **Modules/Classes:** `security-and-reliability.md`.
- **Follow-Up:** Which specialized security tests were written? *(`WebhookDomainAndSsrfSecurityTest`, `AuthAndSecuritySliceTest`, `ProdSecurityProfileIT`, `Phase12UiSecurityAndControllerTest`.)*

---

## Section C — Metric Catalogue, Usage Ingestion & Idempotency (Q18–Q26)

**Q18. How does idempotency handle exact retries vs conflicting payloads?**
- **Short Answer:** Database constraint `uq_usage_events_org_idempotency (organization_id, idempotency_key)` + canonical SHA-256 `payload_hash` comparison.
- **Technical Explanation:** New keys insert and emit outbox records; matching `(key, payload_hash)` returns `DUPLICATE_IGNORED`; same key with differing quantity/timestamp/metric/properties rejects that item as `IDEMPOTENCY_CONFLICT` cleanly inside HTTP `207`.
- **Modules/Classes:** `BatchIngestionService`, `JdbcUsageEventStore`, `V3__init_metering_and_outbox.sql`.
- **Follow-Up:** Why compute canonical hashing? *(So JSON property key order variations don't yield false conflicts on identical semantic replays.)*

**Q19. Why use `JdbcUsageEventStore` with PostgreSQL `UNNEST` instead of JPA `saveAll()`?**
- **Short Answer:** Bypassing Hibernate dirty checking, entity allocation, and `EntityManager` state keeps batch writes up to 1,000 events single-millisecond fast and works natively with `ON CONFLICT DO NOTHING RETURNING`.
- **Technical Explanation:** Hibernate cannot natively bulk-upsert 1,000 rows with `ON CONFLICT ... DO NOTHING RETURNING` cleanly in one statement without round-trip overhead.
- **Modules/Classes:** `JdbcUsageEventStore`, `BatchIngestionServiceTest`.
- **Follow-Up:** Why use UUIDv7 primary keys instead of UUIDv4? *(Monotonic timestamp prefix prevents random B-tree page splits on append-heavy `usage_events`.)*

**Q20. Why not drop a GIN index on `usage_events.properties` (`JSONB`) for filter queries?**
- **Short Answer:** GIN indexes drastically inflate write amplification on high-throughput ingestion; MeterFlow evaluates metric filters inside async workers instead.
- **Technical Explanation:** Ingest commits raw properties quickly without GIN maintenance; async `MetricFilterEvaluator` applies `EQ`, `NEQ`, `IN`, `NOT_IN`, `PREFIX`, `EXISTS`, `GT`, `LT` in-process over cached metric configs.
- **Modules/Classes:** `MetricFilterEvaluator`, `UsageOutboxScheduler`.
- **Follow-Up:** Could multiple metrics aggregate the same raw usage event stream? *(Metric definitions bind by org/code with dynamic filter rules cleanly configured via `MetricCatalogueController`.)*

**Q21. Why distinguish `202 Accepted` from `207 Multi-Status` on ingestion?**
- **Short Answer:** `202` means all items succeeded or cleanly deduplicated with zero errors (`rejectedCount == 0`) while downstream aggregation runs asynchronously; `207` signals partial batch acceptance alongside item-level errors/conflicts.
- **Technical Explanation:** Prevents a single bad item in a 1,000-event telemetry flush from forcing clients to lose or re-send 999 valid events.
- **Modules/Classes:** `UsageIngestionController`, `BatchIngestionService`.
- **Follow-Up:** What status fires if payload length exceeds `maxPayloadBytes` or batch size > `1,000`? *(Envelope fails fast with HTTP `413` / `400` / `422` RFC 9457 error.)*

**Q22. How does ingestion stay decoupled if a 10,000-customer Spring Batch billing job is running?**
- **Short Answer:** Ingestion touches ONLY `usage_events` + `outbox_events` with short transactions and Hikari headroom; billing reads pre-aggregated `usage_aggregations` snapshot cutoffs (`ADR-003`).
- **Technical Explanation:** Zero lock intersection occurs against `invoices`, `billing_runs`, or `usage_aggregations`.
- **Modules/Classes:** `JdbcUsageEventStore`, `BillingWorkerProcessor`, `V3`/`V7`.
- **Follow-Up:** What happens to events ingested mid-billing-run? *(Assigned cleanly to the active open period or evaluated as late-arrivals afterward.)*

**Q23. Notice Phase 0 docs said `(customer_id, idempotency_key)`, whereas code uses `(organization_id, idempotency_key)`—why?**
- **Short Answer:** Multi-tenant enforcement in `V3` anchored tenant isolation at `organization_id` (`uq_usage_events_org_idempotency`), guaranteeing uniqueness across all keys sent by an API tenant.
- **Technical Explanation:** Keeping keys globally unique per SaaS tenant prevents subtle bugs if external customer identifiers collide or migrate while preserving fast composite index lookup.
- **Modules/Classes:** `V3__init_metering_and_outbox.sql`.
- **Follow-Up:** Is this divergence documented? *(Yes, in `MeterFlow-Final-Project-Report.md` Section 4.2.)*

**Q24. How are metric configurations validated so `UNIQUE_COUNT` isn't misconfigured?**
- **Short Answer:** `MetricCatalogueService` validates aggregation rules upon creation/update—requiring non-blank `eventProperty` for `UNIQUE_COUNT` and preventing silent breaking edits on active metrics.
- **Technical Explanation:** `SUM` and `MAXIMUM` require numeric target resolution; archiving rather than deleting preserves historical aggregation lineage (`V3`/`V4`).
- **Modules/Classes:** `MetricCatalogueService`, `MetricCatalogueController`, `MetricCatalogueServiceTest`.
- **Follow-Up:** How are metric definitions cached during high throughput? *(Cached cleanly behind Spring Cache/Redis with invalidation on metric edits.)*

**Q25. Explain how `UsageOutboxScheduler` maintains progress reliably.**
- **Short Answer:** Scheduled polling (`500 ms` default) claims unlocked pending `outbox_events` rows (`FOR UPDATE SKIP LOCKED`), applies incremental aggregation + late classification, updates checkpoints, and handles retries cleanly.
- **Technical Explanation:** Even if multiple threads or restarts run concurrently, row-level skip locks ensure non-overlapping event batches and idempotent updates via `uq_agg_event_proc_scope`.
- **Modules/Classes:** `UsageOutboxScheduler`, `UsageOutboxRelay`, `IncrementalAggregationService`.
- **Follow-Up:** What fallback runs if outbox messages lag or need catch-up? *(`AggregationCatchupService` + `/api/v1/usage/aggregations/recompute`.)*

**Q26. What custom Micrometer metrics observe ingestion health?**
- **Short Answer:** Counters/timers track accepted, duplicate, rejected, expired-beyond-grace events, outbox backlog depth, and processing lag alongside Actuator `/actuator/prometheus`.
- **Technical Explanation:** Lets operators distinguish healthy high-volume ingestion bursts from worker saturation bottlenecks.
- **Modules/Classes:** `MeterFlowObservabilityProperties`, `ObservabilityConfig`, `BatchIngestionService`.
- **Follow-Up:** Does tracing propagate across HTTP to async outbox? *(`correlation_id` propagates via `CorrelationIdFilter` and `OutboxRecord`.)*

---

## Section D — Usage Aggregation & Late Arrivals (Q27–Q34)

**Q27. Why not use HyperLogLog (HLL) for `UNIQUE_COUNT`?**
- **Short Answer:** Financial billing requires **exact** paisa/cent reproducibility (`QA1`); approximate probabilistic sketches can slightly over/under-bill customers.
- **Technical Explanation:** `usage_aggregation_distinct_values` inserts `(aggregation_id, distinct_value_hash)` under `ON CONFLICT DO NOTHING` (`V4`), achieving exact, idempotent cardinality even when events replay or outbox workers retry.
- **Modules/Classes:** `JdbcAggregationStore`, `V4__init_aggregation_engine.sql`.
- **Follow-Up:** What is the space trade-off? *(Linear growth per unique active key within a period window—manageable per billing cycle, easily archived post-close.)*

**Q28. How does `LATEST_VALUE` prevent out-of-order delayed events from overwriting newer usage?**
- **Short Answer:** Conditional updates compare `(event_timestamp > latest_event_timestamp)` with UUIDv7 `usage_event_id` tie-breaking.
- **Technical Explanation:** Ensures strictly monotonic "last value observed" semantics even when older network buffers flush minutes or hours late.
- **Modules/Classes:** `IncrementalAggregationService`, `JdbcAggregationStore`, `AggregationAlgorithmsAndFiltersTest`.
- **Follow-Up:** Does `COUNT` depend on event `quantity`? *(No—`COUNT` counts distinct qualifying event identities irrespective of quantity payload unless metric configuration says otherwise.)*

**Q29. Explain the 72-hour late arrival boundary (`PT72H`).**
- **Short Answer:** Events inside an open window aggregate normally; events arriving within `72 hours` after closed period end become `LATE_WITHIN_GRACE` triggering traceable adjustments; events beyond `72 hours` become `EXPIRED_BEYOND_GRACE` (stored for audit, never auto-billed).
- **Technical Explanation:** Protects closed financial periods from indefinite perpetual drifting while giving realistic distributed SDK retries a clear 3-day settlement window.
- **Modules/Classes:** `LateArrivalClassifier`, `LateEventAdjustmentService` (`credits`), `application.yml` (`late-grace-window: PT72H`).
- **Follow-Up:** Do late-within-grace events rewrite the finalized PDF/invoice? *(No—finalized invoices stay immutable; `late_event_adjustments` in `V8` bill transparently via adjustment workflows.)*

**Q30. What Hibernate 7 / PostgreSQL 17 integration bug did you hit in Phase 4?**
- **Short Answer:** Untyped optional `Instant` parameters in JPQL (`:windowStartFrom is null`) failed SQL type inference under Hibernate 7 + PG 17 (`DEF-001`).
- **Technical Explanation:** PostgreSQL cannot infer parameter type from `(? IS NULL)` without explicit typing; resolved using `cast(:windowStartFrom as timestamp)` in `UsageAggregationJpaRepository` and verified via `Phase4AggregationEngineIT`.
- **Modules/Classes:** `UsageAggregationJpaRepository`, `Phase4AggregationEngineIT`.
- **Follow-Up:** Why didn't simple unit mocks catch that? *(Because H2/mocks don't enforce PG17 wire protocol parameter typing—only Testcontainers caught it!)*

**Q31. How are aggregation runs audited and reprocessed safely?**
- **Short Answer:** `aggregation_runs`, `aggregation_checkpoints`, `usage_aggregation_events`, and `usage_aggregation_revisions` persist execution windows, event counts, and recomputation diffs.
- **Technical Explanation:** Operators can invoke `POST /api/v1/usage/aggregations/recompute` and inspect revisions via `GET /api/v1/usage/aggregations/{id}/trace` cleanly.
- **Modules/Classes:** `UsageAggregationController`, `AggregationQueryAndRecomputationService`, `AggregationTraceabilitySliceTest`.
- **Follow-Up:** Does recomputation duplicate events? *(No—`uq_agg_event_proc_scope` deduplicates processed `(aggregation_id, usage_event_id)` links.)*

**Q32. Why pre-aggregate per `(organization, customer, metric, window)` instead of scanning `usage_events` at billing time?**
- **Short Answer:** Turns a potential multi-million-row billing scan across raw JSONB payloads into `O(1)` indexed reads per customer—essential for billing 10,000 customers under `<= 10 min` (`QA3`).
- **Technical Explanation:** Separates continuous background ingestion cost from month-end billing run latency cleanly.
- **Modules/Classes:** `usage_aggregations` (`V4`), `BillingWorkerProcessor`.
- **Follow-Up:** What window granularities are supported? *(Hourly, daily, monthly, and custom period boundaries aligned cleanly by `SubscriptionQueryApi` / window keys.)*

**Q33. What prevents double counting if a recomputation overlaps live ingestion?**
- **Short Answer:** `uq_agg_event_proc_scope` (`usage_aggregation_events`) and `uq_usage_agg_identity` constraint guards plus checkpoint versioning.
- **Technical Explanation:** Row-level database uniqueness ensures each persisted event contributes once per target aggregation bucket.
- **Modules/Classes:** `V4__init_aggregation_engine.sql`.
- **Follow-Up:** How is `MAXIMUM` recomputed if a late adjustment raises/drops values? *(Re-scans participating events cleanly during recomputation runs into a new revision number.)*

**Q34. What bug would happen if `SUM` used `double` instead of `BigDecimal`?**
- **Short Answer:** IEEE-754 binary fractions (`0.1 + 0.2 != 0.3`) accumulate penny/paisa drift across millions of sub-cent micro-events (`API_TOKENS`), breaking `0.00` reconciliation invariance.
- **Technical Explanation:** Storing quantities in `NUMERIC(24,6)` and computing in `DECIMAL128` keeps summation exact.
- **Modules/Classes:** `Money`, `ArchitectureRulesTest`, `V4`.
- **Follow-Up:** Which test proves precision mathematically? *(`MoneyAndCurrencyTest`, `PricingStrategiesUnitTest`, `LiveSpendServicesAndQa5ReconciliationTest`.)*

---

## Section E — Pricing Engine, Patterns & Financial Math (Q35–Q43)

**Q35. Walk through the exact rounding policy in `ADR-004`.**
- **Short Answer:** Execute all intermediate tier slices, prorations, and tax multiplications at `MathContext.DECIMAL128` (34 digits) with **zero intermediate rounding**, then round **once** at financial output boundaries to scale `2` via `RoundingMode.HALF_EVEN`.
- **Technical Explanation:** Prevents cumulative truncation bias over multi-tier invoices and ensures fair half-even statistical rounding (`0.005 -> 0.00`, `0.015 -> 0.02`).
- **Modules/Classes:** `Money`, `AbstractChargeCalculator`, `TaxCalculator`.
- **Follow-Up:** Why compute tax on subtotal rather than rounding per line? *(Avoids sum-of-rounded-lines mismatch against `subtotal * rate` on totals.)*

**Q36. Distinguish `GRADUATED_TIER` vs `VOLUME_TIER` vs `PACKAGE` pricing.**
- **Short Answer:** `GRADUATED_TIER` slices quantity progressively across brackets (`margin-like`); `VOLUME_TIER` applies a single bracket rate to the **entire** quantity; `PACKAGE` charges discrete blocks of `N` units rounded up via ceiling division.
- **Technical Explanation:** Plus `FreeAllowance` deducts before pricing (`max(0, qty - allowance)`), and `MinimumCommitmentNode` tops up deficits to the contracted floor (`max(floor, calculatedTotal)`).
- **Modules/Classes:** `GraduatedTierPricingStrategy`, `VolumeTierPricingStrategy`, `PackagePricingStrategy`, `MinimumCommitmentNode`.
- **Follow-Up:** Can `tierIndex` start at 1? *(Caught in `DEF-003`: tier validation enforces contiguous 0-based `tierIndex`!)`*

**Q37. How did you prove QA4 (Open/Closed Pricing Extensibility) empirically?**
- **Short Answer:** `PricingExtensionAndContractTest` adds `CustomPeakSurchargeStrategy` (`PEAK_SURCHARGE`) implementing `ChargeCalculator`, registers it via Spring DI in `ChargeCalculatorRegistry`, and runs `PricingCalculationEngine` with **zero changes** to existing strategies or loops.
- **Technical Explanation:** Relies on Spring collecting `List<ChargeCalculator>` dynamically and validating keys cleanly at startup.
- **Modules/Classes:** `ChargeCalculator`, `ChargeCalculatorRegistry`, `PricingExtensionAndContractTest`.
- **Follow-Up:** Ready to add an unseen instructor charge type in defence/checkpoint `C10`? *(Yes—just one new `@Component` implementing `ChargeCalculator` / extending `AbstractChargeCalculator` + unit test.)*

**Q38. Why use both Composite and Visitor patterns in `catalogue`?**
- **Short Answer:** `PlanChargeComposite` models component/commitment trees uniformly (`Composite`), while `PricingBreakdownVisitor` & `ChargeExplanationVisitor` extract audit explanations cleanly without polluting core domain nodes with persistence DTO code (`Visitor`).
- **Technical Explanation:** Directly powers `QA5` single-call calculation explanations stored into `pricing_calculation_lines` and `invoice_lines`.
- **Modules/Classes:** `PlanChargeComposite`, `MinimumCommitmentNode`, `PricingBreakdownVisitor`, `ChargeExplanationVisitor`.
- **Follow-Up:** Where else does MeterFlow use Visitor? *(`InvoiceTraceVisitor` in `invoicing`.)*

**Q39. Why are `PUBLISHED` pricing plan versions immutable?**
- **Short Answer:** Modifying pricing rules in-place would silently alter historical invoice reproducibility, live spend parity, and existing pinned subscriptions (`FR10`).
- **Technical Explanation:** Attempting to edit a `PUBLISHED` `PricingPlanVersion` rejects with HTTP `409 Conflict`; price edits require creating a new incremented draft version and migrating customers explicitly.
- **Modules/Classes:** `PricingCatalogueService`, `PricingPlanController`, `V5__init_pricing_engine.sql`.
- **Follow-Up:** How can admins preview price edits safely? *(Using Phase 11 `PricingSimulationService` in dry-run mode.)*

**Q40. How does `Money` prevent mixed-currency arithmetic bugs?**
- **Short Answer:** Every binary arithmetic or comparison operation asserts `this.currency == other.currency`, throwing `CurrencyMismatchException` on BDT vs USD mismatches.
- **Technical Explanation:** Guaranteed statically across plans, subscriptions, credit accounts, invoices, and payments with zero implicit FX guessing.
- **Modules/Classes:** `Money`, `CurrencyCode`, `CurrencyMismatchException`, `MoneyAndCurrencyTest`.
- **Follow-Up:** Which currencies are supported? *(`BDT` and `USD`, both scale `2`.)*

**Q41. How does `AbstractChargeCalculator` share common logic cleanly without rigid inheritance traps?**
- **Short Answer:** Implements the `Template Method` pattern: fixes invariant steps (currency validation, free allowance subtraction, context check, rounding, trace building) and delegates only the pure quantity-to-gross formula to concrete subclasses.
- **Technical Explanation:** Prevents forgetting free allowances or precision rules in new strategies added under `QA4`.
- **Modules/Classes:** `AbstractChargeCalculator`.
- **Follow-Up:** Can a completely non-allowance custom strategy implement `ChargeCalculator` directly instead? *(Yes, `ChargeCalculatorRegistry` binds the `ChargeCalculator` interface directly.)*

**Q42. How does `PricingCalculationEngine` expose contracts cleanly to `invoicing`, `livespend`, and `simulation`?**
- **Short Answer:** Through explicit interface `PricingEngineApi` (`catalogue.api`) and immutable builder value objects `ChargeCalculationContext` / `ChargeCalculationOutcome`.
- **Technical Explanation:** Downstream modules pass aggregated usage snapshots without touching `catalogue.domain` internals or `PricingPlanVersionJpaRepository`.
- **Modules/Classes:** `PricingEngineApi`, `PricingCalculationService`, `ChargeCalculationContext`, `ChargeCalculationOutcome`.
- **Follow-Up:** Does `PricingEngine` write invoices directly? *(Never—it is purely a stateless/traceable charge computation module.)*

**Q43. How is `PER_SEAT` handled alongside `FLAT_FEE`?**
- **Short Answer:** `PerSeatPricingStrategy` evaluates unit price multiplied by seat count (either configured or derived via `UNIQUE_COUNT` metric aggregation) cleanly through the identical `AbstractChargeCalculator` pipeline.
- **Technical Explanation:** Supports hybrid plans combining fixed platform fees, seat counts, and metered token overages under one plan version.
- **Modules/Classes:** `PerSeatPricingStrategy`, `FlatFeePricingStrategy`.
- **Follow-Up:** Are seats prorated on mid-cycle upgrades? *(Yes—`ProrationCalculator` handles recurring/seat upgrades cleanly.)*

---

## Section F — Subscriptions & Mid-Cycle Proration (Q44–Q50)

**Q44. What states exist in `SubscriptionStateMachine` and which are terminal?**
- **Short Answer:** `PENDING`, `TRIALING`, `ACTIVE`, `PAUSED`, `PAST_DUE`, `SUSPENDED`, `CANCELLED`, `EXPIRED`; the last two (`CANCELLED`, `EXPIRED`) are strictly terminal.
- **Technical Explanation:** Prevents illegal jumps such as reactivating an expired/cancelled contract without creating a fresh subscription cleanly.
- **Modules/Classes:** `SubscriptionStateMachine`, `SubscriptionDomainTest`.
- **Follow-Up:** What triggers `ACTIVE -> PAST_DUE -> SUSPENDED`? *(Synchronized asynchronously via `SubscriptionDunningApi` when `payments` exhausts Day 7 dunning retries.)*

**Q45. Explain immediate vs end-of-period upgrades/downgrades.**
- **Short Answer:** `IMMEDIATE` transitions flip `pricing_plan_version_id` at `effective_at` and record time-fractioned `proration_adjustments` (`unusedCredit` vs `remainingCharge`); `END_OF_PERIOD` stores a `PENDING` `subscription_changes` row applied cleanly at period rollover without proration.
- **Technical Explanation:** `SubscriptionLifecycleBatchProcessor` sweeps due period rollovers and scheduled changes automatically.
- **Modules/Classes:** `SubscriptionManagementService`, `ProrationCalculator`, `SubscriptionLifecycleBatchProcessor`, `V6`.
- **Follow-Up:** How are proration adjustments prevented from being double-billed across retries? *(Consumed markers in `invoice_proration_consumptions` (`V7`).)*

**Q46. How are exact proration fractions calculated?**
- **Short Answer:** `remainingSeconds / totalPeriodSeconds` computed at full `DECIMAL128` precision before multiplying recurring amounts and rounding once at line boundary via `HALF_EVEN`.
- **Technical Explanation:** Avoids coarse 30-day calendar assumptions (`28`/`30`/`31` month variations) cleanly using UTC `Instant` durations.
- **Modules/Classes:** `ProrationCalculator`, `BillingPeriodCalculator`.
- **Follow-Up:** Are metered usage charges prorated by time? *(No—usage charges bill actual consumed usage within each version's effective window; fixed/seat charges prorate by time.)*

**Q47. How does trial expiration vs conversion work?**
- **Short Answer:** `SubscriptionLifecycleBatchProcessor` transitions expired non-converting `TRIALING` subscriptions to `EXPIRED` or converts eligible trials into `ACTIVE` generating their first open billing period (`subscription_periods`).
- **Technical Explanation:** Driven cleanly by `trial_configurations` (`V6`) and full append-only records in `subscription_history`.
- **Modules/Classes:** `SubscriptionLifecycleBatchProcessor`, `SubscriptionManagementService`.
- **Follow-Up:** Is subscription state audit preserved across every mutation? *(Yes—`subscription_history` stores old/new state, old/new version, actor, and timestamps.)*

**Q48. What schema bug (`DEF-002`) surfaced during subscription idempotency integration?**
- **Short Answer:** `idempotency_records.scope_type` (`VARCHAR(50)` in `V6`) threw SQL length exceptions on 55-char `SUBSCRIPTION_CHANGE:<uuid>` and 54-char `BUDGET_CREATE:<uuid>` scopes.
- **Technical Explanation:** Resolved by creating immutable migration `V12__widen_idempotency_scope_type.sql` widening `scope_type` to `VARCHAR(100)` without touching applied `V6`.
- **Modules/Classes:** `V12__widen_idempotency_scope_type.sql`, `JdbcCommandIdempotencyService`.
- **Follow-Up:** Why never edit `V6` directly? *(Violates Flyway checksum immutability on deployed databases.)*

**Q49. How does pausing affect billing?**
- **Short Answer:** Transitions `ACTIVE -> PAUSED` cleanly in `SubscriptionStateMachine`, preserving history and halting normal active renewals until resumed (`PAUSED -> ACTIVE`).
- **Technical Explanation:** Only allowed state transitions pass domain validation (`SubscriptionDomainTest`).
- **Modules/Classes:** `SubscriptionStateMachine`, `SubscriptionController`.
- **Follow-Up:** Can a paused subscription still be cancelled? *(Yes—`PAUSED -> CANCELLED` is explicitly valid.)*

**Q50. If an admin publishes pricing plan v2, do existing v1 customers automatically get charged v2 prices?**
- **Short Answer:** Never—subscriptions pin explicitly to `pricing_plan_version_id` (`FR10`), preserving contractual stability until explicit customer/admin migration.
- **Technical Explanation:** Guarantees mid-month catalog edits cannot accidentally corrupt active recurring agreements.
- **Modules/Classes:** `subscriptions` (`V6`), `SubscriptionServiceTest`.
- **Follow-Up:** Can `v1` and `v2` coexist cleanly in the same Spring Batch run? *(Yes—each subscription resolves its own pinned version ID.)*

---

## Section G — Spring Batch Billing, Tax & Invoicing (Q51–Q58)

**Q51. How does `BillingBatchConfiguration` parallelize billing safely across 10,000 customers?**
- **Short Answer:** Stages eligible period items in `BillingRunPreparationTasklet`, splits work via `BillingPartitioner` into `8` partitions processed by `4` worker threads in chunks of `50`.
- **Technical Explanation:** Each worker processes small 50-customer transactions reading pre-aggregated usage (`O(1)` reads), bounding Hikari connections (`<= 4`–`8` leaving headroom within pool `30`) and heap delta (`16 MB` observed in `BillingQa3BenchmarkTest`).
- **Modules/Classes:** `BillingBatchConfiguration`, `BillingPartitioner`, `BillingWorkerProcessor`, `BillingWorkerWriter`.
- **Follow-Up:** Why chunk size `50` instead of `5,000`? *(Smaller rollback blast radius and tiny working heap on 8 GB laptops.)*

**Q52. Prove why restarting a crashed Spring Batch billing run cannot create duplicate invoices.**
- **Short Answer:** Two complementary layers: `billing_run_items` (`SUCCEEDED` skipped on restart via `BillingPartitionItemReader` + Spring Batch `BATCH_*` step checkpoints) AND database partial unique constraint `uq_invoice_active_sub_period` on `invoices`.
- **Technical Explanation:** Even under forced worker crashes, restarting resumes remaining `PENDING`/`FAILED` items while PostgreSQL rejects duplicate active invoices at commit time.
- **Modules/Classes:** `BillingRunService`, `BillingPartitionItemReader`, `V7__init_billing_and_invoicing.sql`, `Phase7BillingEngineIT`.
- **Follow-Up:** What if 1 of 10,000 customers has bad tax metadata? *(Fault-tolerant `BillingItemSkipListener` isolates that single customer to `FAILED` while healthy 9,999 customers complete!)*

**Q53. How does `TaxCalculator` support `EXCLUSIVE` vs `INCLUSIVE` VAT rules?**
- **Short Answer:** `EXCLUSIVE` adds computed VAT atop net subtotal (`gross = net + tax`); `INCLUSIVE` backs out embedded VAT from gross prices (`tax = gross * rate / (100 + rate)`), rejecting mixed modes on one invoice (`INVALID_TAX_CONFIGURATION`).
- **Technical Explanation:** Effective-dated `tax_rules` filter by reference timestamp and execute in `DECIMAL128` before single-point `HALF_EVEN` scale-2 rounding (`ADR-004`).
- **Modules/Classes:** `TaxCalculator`, `InvoicingDomainAndTaxTest`, `V7`.
- **Follow-Up:** What if two active tax rules share the same code at one timestamp? *(`TaxCalculator` fails loudly preventing accidental double VAT taxation!)*

**Q54. How are human-readable sequential invoice numbers assigned safely under parallel worker threads?**
- **Short Answer:** `JdbcInvoiceNumberAllocator` allocates monotonic per-organization numbers enforced by `uq_invoice_org_number` without creating lock deadlocks across chunks.
- **Technical Explanation:** Persists structured `InvoiceNumber` (`INV-...`) upon invoice persistence cleanly.
- **Modules/Classes:** `JdbcInvoiceNumberAllocator`, `InvoiceNumber`, `V7`.
- **Follow-Up:** Can two organizations generate the same formatted prefix independently? *(Yes—scoped cleanly per `organization_id`.)*

**Q55. Explain database-level invoice immutability in `V7`.**
- **Short Answer:** PostgreSQL triggers (`fn_prevent_*`) block SQL `UPDATE` and `DELETE` on `FINALIZED`/`VOIDED` `invoices`, `invoice_lines`, and `invoice_tax_lines` directly inside the database engine.
- **Technical Explanation:** Protects accounting integrity against both application bugs and direct SQL script mistakes (`InvoicingDomainAndTaxTest` + `Phase7BillingEngineIT`).
- **Modules/Classes:** `InvoiceStateMachine`, `InvoiceFinalizer`, `V7__init_billing_and_invoicing.sql`.
- **Follow-Up:** How are legitimate post-finalization errors corrected? *(Explicitly via Phase 8 `credit_notes`, `disputes`, and `correction_requests`—never silent mutation.)*

**Q56. How does QA5's single-call invoice explanation work (`GET /api/v1/invoices/{invoiceId}/trace`)?**
- **Short Answer:** Returns complete persisted invoice lines, tax lines, linked `UsageAggregation` metadata, proration adjustments, and `PricingCalculationTraceResponse` JSONB details in a single endpoint.
- **Technical Explanation:** Built cleanly by `InvoiceTraceVisitor` during generation so historical explanations never degrade even if pricing plans change later.
- **Modules/Classes:** `InvoiceController`, `InvoiceTraceVisitor`, `Phase7BillingEngineIT`.
- **Follow-Up:** Notice Phase 0 `QA5` called the path `/explain`, whereas Phase 7 implemented `/trace`—why note that? *(Because Phase 14 docs always report the real implemented controller contract verbatim!)*

**Q57. How accurate was the in-JVM `BillingQa3BenchmarkTest` and what caveat applies?**
- **Short Answer:** `10,000` calculations ran in **`0.6853 s` (`14,592.5 customers/sec`)** with only **`16 MB` heap delta** across `8` partitions / `4` threads; caveat: this measured pure JVM compute without live PostgreSQL `10k` I/O overhead.
- **Technical Explanation:** Disclosed candidly alongside `phase-13/environment-and-hardware.md`; full PostgreSQL 10k run awaits an unthrottled Docker host.
- **Modules/Classes:** `BillingQa3BenchmarkTest`, `docs/quality/qa3-billing-performance-evidence.md`.
- **Follow-Up:** Why do we still expect `<= 10 min` (`16.7 cust/sec` target) easily on live PG? *(Because pre-aggregated `O(1)` reads avoid scanning raw events and in-JVM CPU cost took `< 0.7 s`.)*

**Q58. How are available customer prepaid credits applied automatically during invoice finalization?**
- **Short Answer:** `invoicing` coordinates via `CreditQueryApi` / `credits` service boundaries using idempotent application keys (`uq_credit_app_org_idem`), deducting up to net payable balance without allowing negative credit balances.
- **Technical Explanation:** Writes immutable `credit_applications` and signed ledger entries in `credit_ledger_entries`.
- **Modules/Classes:** `CreditApplicationService`, `CreditAccountAndApplicationController`, `V8`.
- **Follow-Up:** What if a credit expires before finalization? *(`CreditExpirationScheduler` marks expired lots via FEFO ordering beforehand.)*

---

## Section H — Credits Ledger, Live Spend & Redis (Q59–Q68)

**Q59. Why never store prepaid balance as just a mutable integer/decimal column?**
- **Short Answer:** Mutable columns lose audit history; MeterFlow backs `credit_accounts` (guarded by `@Version` + SQL `balance >= 0`) with immutable signed `credit_ledger_entries` so balance is provably reconcilable via `SUM(ledger)`.
- **Technical Explanation:** Trigger guards (`V8`) prevent rewriting past grants, applications, expirations, or reversals (`CreditsDomainAndLedgerTest`).
- **Modules/Classes:** `CreditAccountAndGrantService`, `CreditAccountAndApplicationController`, `V8`.
- **Follow-Up:** What does `POST /api/v1/customers/{id}/credits/reconcile` verify? *(Checks materialized balance parity against summed immutable ledger rows.)*

**Q60. Explain FEFO in `FefoGrantAllocator`.**
- **Short Answer:** **First-Expired, First-Out**: consumes credit grants ordered by earliest upcoming `expires_at` (with non-expiring grants last), minimizing unfair forfeiture for customers.
- **Technical Explanation:** Deterministic allocation tested cleanly in `CreditsDomainAndLedgerTest`.
- **Modules/Classes:** `FefoGrantAllocator`, `CreditExpirationScheduler`, `V8`.
- **Follow-Up:** What happens if a grant is reversed after partial usage? *(`CreditReversal` accounts strictly for remaining unused portions cleanly.)*

**Q61. Walk through billing disputes and correction approvals (`Phase 8`).**
- **Short Answer:** Customers/operators file a `dispute` against a finalized invoice (`OPEN -> UNDER_REVIEW -> AWAITING_INFO -> RESOLVED/REJECTED -> CLOSED`), and approved `correction_requests` generate finalized `credit_notes` or balance adjustments via two-person approval gates.
- **Technical Explanation:** Enforced by `DisputeStateMachine` and `CreditNoteStateMachine`; original finalized invoices stay untouched (`V8` immutability triggers).
- **Modules/Classes:** `DisputeAndCorrectionService`, `CreditNoteService`, `Phase8CreditsEngineIT`.
- **Follow-Up:** Can one finalized correction spawn duplicate credit notes on retry? *(No—enforced by unique index `uq_cn_corr_req` in `V8`.)*

**Q62. How does Live Spend (`Phase 9`) guarantee `< 60 s` freshness while staying financially consistent?**
- **Short Answer:** `LiveSpendCacheService` sets a **`PT60S` (60s) Redis TTL**, refreshed proactively by `LiveSpendRefreshWorker` (`5s` fixed delay) and `UsageOutboxScheduler` signals, invoking the identical `PricingEngineApi` + `TaxEstimationApi` (`ADR-006`).
- **Technical Explanation:** Eliminates estimate formula drift (`LiveSpendServicesAndQa5ReconciliationTest` measured **`0.0000%` error** across `EXCLUSIVE` `3220.00 BDT` and `INCLUSIVE` `2800.00 BDT`).
- **Modules/Classes:** `LiveSpendCalculationService`, `LiveSpendCacheService`, `LiveSpendRefreshWorker`.
- **Follow-Up:** Can a customer spam `POST /api/v1/customer/spend/refresh` to DoS the DB? *(Protected by `LiveSpendRefreshRateLimiter`.)*

**Q63. How do we guarantee customers know Live Spend is an estimate rather than a legal bill?**
- **Short Answer:** API payloads carry explicit estimate flags/warnings and UI `/portal/spend` renders clear `ESTIMATE` indicators explaining un-ingested/late usage caveats.
- **Technical Explanation:** Never alters `invoices` or payment obligations (`Phase9LiveSpendEngineIT`).
- **Modules/Classes:** `LiveSpendController`, `CustomerPortalController`.
- **Follow-Up:** What happens if Redis crashes completely? *(`LiveSpendCalculationService` recomputes identically from PostgreSQL `usage_aggregations`.)*

**Q64. Why deduplicate 50%, 80%, and 100% budget alerts in PostgreSQL instead of Redis?**
- **Short Answer:** Redis eviction under `allkeys-lru` (`192mb`) would forget fired alerts and spam customers repeatedly; PostgreSQL `budget_threshold_alerts` enforces `uq_bta_dedup UNIQUE (budget_id, billing_period_key, threshold_percent)` (`V9`).
- **Technical Explanation:** Guarantees at-most-once alert dispatch per threshold per period even after complete cache loss (`LiveSpendDomainAndThresholdTest`).
- **Modules/Classes:** `BudgetThresholdEvaluationService`, `V9__init_live_spend_and_budgets.sql`.
- **Follow-Up:** What downstream actions trigger on `100%` breach? *(Persisted `notifications` row + signed `usage.threshold_reached` webhook delivery.)*

**Q65. What throughput did `LiveSpendBenchmarkTest` achieve?**
- **Short Answer:** `2,000` evaluation iterations finished in **`447 ms`** (`p50 = 111.084 us`, `p95 = 440.458 us`, `p99 = 1665.917 us`, `0` errors).
- **Technical Explanation:** Confirms sub-2ms `p99` calculation overhead inside JVM (`phase-9/performance-results.md`), while full HTTP `k6` load (`live-spend-load.js`) remains pending.
- **Modules/Classes:** `LiveSpendBenchmarkTest`, `scripts/performance/live-spend-load.js`.
- **Follow-Up:** Notice Phase 9 fixed `ReportingQueryService` TX mode in Phase 12 (`DEF-004`)—why? *(Updating `spend_estimates` snapshots required read-write transaction propagation.)*

**Q66. How does `SpendCalculationAggregator` preserve decimal parity?**
- **Short Answer:** Uses strict `Money` and `BigDecimal` aggregation across active subscriptions, metrics, taxes, and eligible credits matching `InvoiceDraftCalculator` semantics.
- **Technical Explanation:** Avoids re-implementing custom JS or SQL approximations (`LiveSpendServicesAndQa5ReconciliationTest`).
- **Modules/Classes:** `SpendCalculationAggregator`, `LiveSpendCalculationService`.
- **Follow-Up:** Does live spend compute currency conversion? *(No—respects strict single currency per subscription.)*

**Q67. How do `notification` events stay decoupled from `livespend` and `payments`?**
- **Short Answer:** `BudgetThresholdNotificationListener` and `PaymentAndDunningNotificationListener` consume Spring Modulith events and persist deduplicated `notifications` (`uq_notif_org_src_channel`).
- **Technical Explanation:** Failures inside notification formatting never abort financial commits (`Phase9LiveSpendEngineIT`, `Phase10PaymentsAndDunningEngineIT`).
- **Modules/Classes:** `BudgetThresholdNotificationListener`, `PaymentAndDunningNotificationListener`, `V9`.
- **Follow-Up:** Can users mark notifications read in `/portal/notifications`? *(Yes—`POST /api/v1/customer/notifications/{id}/read`.)*

**Q68. What caused `DEF-003` during Phase 9 test authoring?**
- **Short Answer:** Passing 1-based `tierIndex` instead of expected 0-based indexing violated `TierSpec` contiguous index invariants, caught early by specification validation.
- **Technical Explanation:** Enforcing contiguous `[0..n-1]` tier indices protects against silent gap pricing holes.
- **Modules/Classes:** `TierSpec`, `PricingConfigurationValidator`.
- **Follow-Up:** Does validator also catch overlapping tier bounds? *(Yes—validated cleanly before `PUBLISHED` state.)*

---

## Section I — Payments, Dunning, Webhooks, Simulator & UI (Q69–Q78)

**Q69. How does `MockPaymentProvider` stay deterministic for automated testing and live demos?**
- **Short Answer:** Implements `PaymentProvider` SPI using configurable rule outcomes (`SUCCEEDED`, `FAILED`, `REQUIRES_REVIEW`, timeout/declines) manageable via `PlatformMockPaymentController`.
- **Technical Explanation:** Lets developers and CI simulate Card Declined -> Day 1 fail -> Day 3 recovery identically without paid Stripe sandboxes (`PaymentsDomainAndMockProviderTest`).
- **Modules/Classes:** `PaymentProvider`, `MockPaymentProvider`, `PlatformMockPaymentController`.
- **Follow-Up:** What stops concurrent double-payment on the same invoice? *(Partial unique index `uq_payments_one_inflight_invoice` + `uq_payments_org_idempotency` in `V10`.)*

**Q70. Walk through the Day 1 / Day 3 / Day 7 Dunning state progression.**
- **Short Answer:** Initial payment failure opens `dunning_records` (`PAST_DUE`), scheduling `payment_retries` for `+1d`, `+3d`, `+7d` (`uq_retry_dunning_day`). Polling (`DunningRetryScheduler`) retries attempts; recovery reactivates subscriptions (`SubscriptionDunningApi`), while Day 7 failure transitions to `SUSPENDED`.
- **Technical Explanation:** Every retry writes immutable `payment_attempts` rows preserving complete audit history.
- **Modules/Classes:** `DunningService`, `DunningRetryScheduler`, `Phase10PaymentsAndDunningEngineIT`, `V10`.
- **Follow-Up:** Can an operator manually trigger retries or write off dunning? *(Yes—`POST /api/v1/dunning/run-due-retries` and `/write-off`.)*

**Q71. How does `webhook` prevent Server-Side Request Forgery (SSRF) and DNS rebinding?**
- **Short Answer:** `WebhookUrlValidator` mandates HTTPS (outside local dev overrides) and blocks private/loopback CIDRs at registration; `JdkWebhookDnsResolver` re-resolves and validates destination IPs immediately at HTTP dispatch time (`Phase 11`).
- **Technical Explanation:** Stops attackers from registering a public hostname whose DNS TTL flips to `169.254.169.254` or `127.0.0.1` right before delivery (`WebhookDomainAndSsrfSecurityTest`).
- **Modules/Classes:** `WebhookUrlValidator`, `JdkWebhookDnsResolver`, `WebhookDeliveryService`.
- **Follow-Up:** What about redirects? *(Redirects and oversized response bodies are restricted, plus connect/read timeouts enforced.)*

**Q72. How are webhook secrets protected at rest and payloads verified by receivers?**
- **Short Answer:** Secrets are encrypted in `webhook_endpoint_secrets` using `AesGcmSecretEncryptor` (AES-256-GCM via `METERFLOW_WEBHOOK_ENCRYPTION_KEY`) and never returned in API responses; payloads ship `X-MeterFlow-Signature: t=<epoch>,v1=<HMAC-SHA256>`.
- **Technical Explanation:** Supports secret rotation (`uq_wh_one_active_secret`) and manual replay (`POST /api/v1/customer/webhook-deliveries/{id}/replay`) appending `webhook_delivery_attempts`.
- **Modules/Classes:** `AesGcmSecretEncryptor`, `WebhookHmacSigner`, `WebhookEndpointController`, `V11`.
- **Follow-Up:** Which 3 required events are emitted? *(`invoice.finalised`, `payment.failed`, `usage.threshold_reached`.)*

**Q73. How does `PricingSimulationService` (`Phase 11`) guarantee historical invoices are never altered?**
- **Short Answer:** Loads closed-period `UsageAggregationQueryApi` snapshots and invokes `PricingEngineApi` read-only against candidate `PricingPlanVersion`s, persisting variance solely in `pricing_simulations` + `pricing_simulation_lines`.
- **Technical Explanation:** Computes exact money delta, percentage change, and rule-level explanations (`PricingRuleExplainer`, `SimulationComparisonCalculator`) audited cleanly via `/admin/simulator`.
- **Modules/Classes:** `PricingSimulationService`, `PricingRuleExplainer`, `SimulationComparisonCalculator`, `Phase11WebhooksAndSimulationEngineIT`.
- **Follow-Up:** Can simulations rerun deterministically later? *(Yes—`POST /api/v1/admin/pricing-simulations/{id}/rerun` compares historical inputs cleanly.)*

**Q74. Why choose Thymeleaf + Chart.js in `reporting` (`Phase 12`) over a separate React SPA?**
- **Short Answer:** Single deployable Spring Boot container fitting inside 8 GB RAM (`2 GB` app container), zero build/Node microservice drift, server-side RBAC template rendering, and shared session security.
- **Technical Explanation:** `AdminPortalController` (17 routes) and `CustomerPortalController` (12 routes) consume `/api/v1/reporting/**` analytics + backend services strictly with zero duplicated JS financial logic (`Phase12ReportingAndWorkflowTest`).
- **Modules/Classes:** `ReportingController`, `AdminPortalController`, `CustomerPortalController`.
- **Follow-Up:** What SQL bug (`DEF-005`) occurred in Phase 12 reporting? *(Missing whitespace token before `GROUP BY` in `ReportingJdbcRepository`, caught directly by PG 17 Testcontainers IT!)*

**Q75. Why does `reporting` use JDBC native aggregations in `ReportingJdbcRepository`?**
- **Short Answer:** Analytical rollups across revenue trends, top usage series, and customer health summaries execute concisely in native SQL without pulling thousands of JPA entity graphs into heap.
- **Technical Explanation:** Tested end-to-end against PostgreSQL 17 in `Phase12UiAndReportingIT`.
- **Modules/Classes:** `ReportingJdbcRepository`, `ReportingQueryService`, `Phase12UiAndReportingIT`.
- **Follow-Up:** What happens if someone without `OWNER`/`ADMIN`/`FINANCE` hits `/admin`? *(Redirected safely to `/forbidden` with HTTP `403` verified in `Phase12UiSecurityAndControllerTest`.)*

**Q76. How does UI context switching between organizations stay secure (`UiAuthController`)?**
- **Short Answer:** `POST /ui/context/organization` verifies `OrganizationAccessApi` membership before updating the active organization ID inside server-side `METERFLOW_SESSION`, guarded by CSRF.
- **Technical Explanation:** Prevents tampered client form fields from reading another organization's dashboard (`UiSessionContextService`).
- **Modules/Classes:** `UiAuthController`, `UiSessionContextService`.
- **Follow-Up:** Where do expired browser sessions route? *(`/session-expired` or `/login` via `SecurityConfig`.)*

**Q77. How does Webhook delivery handle persistent failures cleanly?**
- **Short Answer:** Schedules 7 automatic exponential backoff attempts (`60s, 300s, 900s, 3600s, 21600s, 86400s`) via `WebhookRetryPolicy`, logging status codes and sanitized errors in `webhook_delivery_attempts` and marking exhausted items dead-lettered for manual replay.
- **Technical Explanation:** Persisted cleanly in `V11` without holding memory timers across JVM restarts (`WebhookDeliveryAndReplayWorkflowTest`).
- **Modules/Classes:** `WebhookRetryPolicy`, `WebhookDeliveryScheduler`, `WebhookDeliveryService`.
- **Follow-Up:** Can one source event spawn duplicate deliveries per endpoint? *(Prevented by `uq_wh_delivery_event_endpoint`.)*

**Q78. How does `PaymentExecutionService` compute payable balance safely after credits & credit notes?**
- **Short Answer:** Queries invoice totals + applied credits + finalized credit notes + succeeded payments via module contracts without duplicating `credits` ledger math (`credits.CreditQueryApi` + `invoicing.InvoiceQueryApi`).
- **Technical Explanation:** Rejects drafts, voided invoices, overpayments, and cross-currency attempts before calling `MockPaymentProvider`.
- **Modules/Classes:** `PaymentExecutionService`, `PaymentsAndDunningWorkflowTest`.
- **Follow-Up:** What if a mock rule returns uncertain timeout (`REQUIRES_REVIEW`)? *(Enters manual review resolvable via `POST /api/v1/payments/{id}/resolve-review`.)*

---

## Section J — Quality Verification, Trade-offs & Academic Honesty (Q79–Q85)

**Q79. Why do you explicitly state QA1, QA2, and QA3 live benchmarks are `PARTIAL / PENDING` rather than projecting throughput numbers?**
- **Short Answer:** Strict academic & engineering integrity: never claim measured performance you didn't actually run on the target stack.
- **Technical Explanation:** `phase-13/environment-and-hardware.md` records the real local constraint (`3 CPUs / ~1.7 GiB Docker VM RAM`, missing `k6` CLI). Consequently, we report **measured** numbers honestly (`161/161` unit/slice tests, `13` Testcontainers `*IT` classes, `BillingQa3BenchmarkTest` `0.6853 s` in-JVM, `LiveSpendBenchmarkTest` `2k` in `447 ms`, `QA5` `0.0000%` error) and flag live PG/k6 full-scale saturation runs as unexecuted.
- **Modules/Classes:** `docs/implementation/phase-13/environment-and-hardware.md`, `docs/final/testing-and-quality-assurance.md`.
- **Follow-Up:** Are the load harnesses themselves ready to execute once provisioned? *(Yes—`scripts/performance/ingestion-load.js`, `aggregation-load.js`, `live-spend-load.js`, `Qa1DatasetGenerator`, and `Qa1ReferenceCalculator` are all in repo.)*

**Q80. What is the status of Requirement `C10` (Instructor Checkpoint Change Request)?**
- **Short Answer:** **Pending Instructor Input.** No unseen change request has been assigned yet, and we deliberately refused to fabricate one.
- **Technical Explanation:** Meanwhile, `PricingExtensionAndContractTest` proves `QA4` Open/Closed readiness mechanically right now (`CustomPeakSurchargeStrategy`).
- **Modules/Classes:** `development-history-and-change-request.md`, `PricingExtensionAndContractTest`.
- **Follow-Up:** How fast can you implement an actual checkpoint extension live? *(Typically 1 new class implementing `ChargeCalculator` or `MetricFilter` predicate + unit test, without modifying existing core logic.)*

**Q81. Why does Git history start cleanly at commit `fe274aa` (`chore: import MeterFlow phases 0-12 source tree`)?**
- **Short Answer:** Earlier phase work was imported into Git at commit `fe274aa`, followed by surgical post-import commits (`8f99a9a`) and Phase 13/14 artifacts; rather than faking backdated phase commits, this history gap is candidly recorded under `C11`.
- **Technical Explanation:** Maintains verifiable auditability aligned with repository `git log`.
- **Modules/Classes:** `development-history-and-change-request.md`.
- **Follow-Up:** Where is phase-by-phase build evidence preserved instead? *(In the comprehensive `docs/implementation/phase-*-report.md` and `test-execution-report*.md` artifacts per phase.)*

**Q82. Summarize the top 3 real defects Testcontainers and integration tests caught that unit mocks missed.**
- **Short Answer:** (1) `DEF-002`: `VARCHAR(50)` `scope_type` overflow fixed via Flyway `V12`; (2) `DEF-001`: Hibernate 7 / PostgreSQL 17 null parameter type inference fixed via explicit SQL cast; (3) `DEF-005`/`DEF-006`: Reporting native SQL whitespace & Spring Security 7 dual-channel CSRF/session entry points.
- **Technical Explanation:** Demonstrates genuine value of testing against real PostgreSQL 17, Spring Security filter chains, and Redis 7 containers rather than H2 alone.
- **Modules/Classes:** `V12__widen_idempotency_scope_type.sql`, `UsageAggregationJpaRepository`, `SecurityConfig`.
- **Follow-Up:** How did Testcontainers protect Phase 12 UI checks? *(`Phase12UiAndReportingIT` exercised real SQL reporting aggregations against PG 17 + Redis 7.)*

**Q83. If MeterFlow scaled to 100M usage events/day, what two bottlenecks would appear first and how does the architecture adapt?**
- **Short Answer:** (1) Single-table `usage_events` B-tree growth -> solved cleanly via PostgreSQL monthly declarative range partitioning (`PARTITION BY RANGE (event_timestamp)`); (2) Single-instance JDBC ingestion -> solved cleanly by extracting `metering` ingestion workers into stateless replicas behind a load balancer since `ModularityTests` already isolates boundaries.
- **Technical Explanation:** `UUIDv7` keys, chunked outbox decoupling, and `ChargeCalculator` interfaces require zero domain rewrites during horizontal extraction.
- **Modules/Classes:** `limitations-and-future-work.md`, `metering`.
- **Follow-Up:** What about Spring Batch billing at 1M customers? *(Move from single-node partition threads to Spring Batch Remote Partitioning over message workers while reusing identical `BillingWorkerProcessor` logic.)*

**Q84. Why forbid `double` in tests/architecture rules instead of just writing a style-guide bullet?**
- **Short Answer:** Written style rules get ignored under deadline pressure; failing the CI build via `ArchitectureRulesTest` guarantees floating-point regression can never merge into `com.meterflow.*` business modules.
- **Technical Explanation:** Shifts financial precision from human memory to deterministic compiler/CI enforcement.
- **Modules/Classes:** `ArchitectureRulesTest`.
- **Follow-Up:** Does `ArchitectureRulesTest` check controller dependency rules too? *(Yes—enforces layer isolation and bans field injection across all 14 modules.)*

**Q85. What is the single strongest architectural takeaway from MeterFlow?**
- **Short Answer:** Combining strict PostgreSQL financial invariants (unique idempotency constraints, immutability triggers, append-only credit ledgers, outbox checkpoints) with mechanically verified Spring Modulith boundaries creates enterprise billing reliability inside a lean, understandable codebase.
- **Technical Explanation:** Every design pattern (`Strategy`, `Template Method`, `Registry`, `Composite`, `Visitor`, `State`, `Observer`) traces 1:1 to a concrete functional or quality target without distributed bloat.
- **Modules/Classes:** Full 14-module codebase + `ModularityTests` + `ArchitectureRulesTest`.
- **Follow-Up:** Would you rebuild this in microservices if starting over for this scale? *(No—modular monolith proved strictly superior for ACID financial workflows within an 8 GB memory envelope.)*
