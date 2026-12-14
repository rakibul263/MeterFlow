# Financial Correctness and Accounting Invariants

MeterFlow enforces financial correctness across decimal arithmetic, currency isolation, event deduplication, immutable finalized documents, credit custody, tax computation, proration, and live spend estimation parity.

---

## 1. Decimal Precision & Currency Rules (`ADR-004`)

- **Banned Floating Point:** `float`, `Float`, `double`, and `Double` fields are forbidden across every business module by [`ArchitectureRulesTest`](../../src/test/java/com/meterflow/ArchitectureRulesTest.java) (`noFloatingPointPrimitivesInBusinessPackages`).
- **Canonical Money Value Object ([`Money`](../../src/main/java/com/meterflow/shared/domain/Money.java)):** Stores immutable `BigDecimal amount` paired with `CurrencyCode` (`BDT` or `USD`, minor scale `2`).
- **Cross-Currency Guard:** Adding, subtracting, or comparing mismatched currencies raises `CurrencyMismatchException`. No implicit FX conversion exists anywhere in the engine; one pricing plan, subscription, credit account, invoice, and payment share a strict currency boundary.
- **Intermediate Precision & Single-Point Rounding:** All intermediate multiplications, proration time fractions, tier splits, and tax ratios execute in `MathContext.DECIMAL128` (`34` significant digits) without truncating intermediate steps. Minor-unit rounding occurs **once** at the financial line / total boundary using `RoundingMode.HALF_EVEN` (Banker's Rounding).

---

## 2. Database Column Precisions (`V3`–`V11`)

| Domain Quantity | PostgreSQL Precision | Rationale |
|---|---|---|
| Usage event quantity / aggregated total | `NUMERIC(24,6)` | Supports fractional storage GB, sub-token precision, and high-volume sums without overflow |
| Unit prices & tier rates | `NUMERIC(19,6)` | Preserves fractional per-unit pricing (e.g., `$0.000250` per AI token) cleanly |
| Invoice totals, line amounts, credit balances | `NUMERIC(19,4)` (rounded to scale `2` on `Money`) | Eliminates intermediate storage loss while scaling accurately to `999,999,999,999,999.9999` |
| Tax percentages & proration ratios | `NUMERIC(7,4)` / `DECIMAL128` | Captures exact fractional statutory rates (e.g., `15.0000%` VAT) |

---

## 3. Event Ingestion & Aggregation Conservation Invariants

1. **Tenant-Scoped Event Idempotency:** Every usage event is keyed by `uq_usage_events_org_idempotency UNIQUE (organization_id, idempotency_key)` (`V3`). Replays with an identical SHA-256 `payload_hash` become `DUPLICATE_IGNORED` without double counting; replays changing quantity, metric, customer, timestamp, or properties reject with `IDEMPOTENCY_CONFLICT`.
2. **Exact `UNIQUE_COUNT` Without Sampling:** `usage_aggregation_distinct_values` records distinct property hashes under `INSERT ... ON CONFLICT DO NOTHING`, preserving exact cardinality across async outbox worker retries.
3. **Timestamp + ID Tie-Breaking (`LATEST_VALUE`):** Out-of-order delayed telemetry cannot overwrite fresher readings because updates compare `(event_timestamp, usage_event_id)` monotonically.
4. **72-Hour Grace Window Boundary (`PT72H`):**
   - Events inside open periods aggregate directly.
   - Events received `<= period_end + 72h` after period closure become `LATE_WITHIN_GRACE` and emit traceable `late_event_adjustments` (`V8`) without mutating historical finalized invoices.
   - Events received `> period_end + 72h` persist strictly as `EXPIRED_BEYOND_GRACE` for auditability and are excluded from automated charges.

---

## 4. Pricing, Proration & Tax Invariants

- **Free Allowance & Tiers (`AbstractChargeCalculator`):** `billableQuantity = max(0, rawQuantity - freeAllowance)`. Graduated brackets allocate slices sequentially `[lower, upper]`; volume tiers match the single bracket enclosing total quantity; packages apply integer ceiling steps `ceil(billable / packageSize)`.
- **Proration (`ProrationCalculator`):** Mid-cycle plan upgrades/downgrades prorate recurring fixed/seat charges proportionally by exact seconds (`remainingSeconds / totalPeriodSeconds`) in `DECIMAL128` before rounding once to currency minor scale.
- **Tax Calculation (`TaxCalculator`):** Effective rules matching the invoice reference timestamp sort deterministically by `(priorityOrder, code, id)`. Mixing `EXCLUSIVE` (tax added atop subtotal: `gross = subtotal + tax`) and `INCLUSIVE` (tax extracted out of gross price: `net = gross - tax`) rules on one invoice is explicitly rejected with `INVALID_TAX_CONFIGURATION`, preventing ambiguous VAT totals.

---

## 5. Immutable Invoices & Ledger Conservation (`V7`–`V8`)

- **Database Trigger Enforcement:** PostgreSQL `V7` and `V8` triggers (`fn_prevent_*`) abort SQL `UPDATE` or `DELETE` mutations against `FINALIZED`/`VOIDED` `invoices`, `invoice_lines`, `invoice_tax_lines`, `credit_ledger_entries`, `credit_notes`, and `credit_note_lines`.
- **Single Active Periodic Invoice Per Period:** Partial unique index `uq_invoice_active_sub_period` (`V7`) prevents Spring Batch partition retries or concurrent API calls from ever generating duplicate periodic invoices.
- **Append-Only Credit Custody (`V8`):** Credit balances on `credit_accounts` carry `@Version` optimistic locking and SQL `balance >= 0` guards, backed by `credit_ledger_entries` (grants, FEFO expirations, invoice applications, reversals, adjustments) so ledger balance equals `SUM(signed_entries)` at any instant.

---

## 6. Live Spend Estimate Parity Invariant (`QA5`)

`LiveSpendCalculationService` invokes the identical stateless `PricingEngineApi` (`catalogue`) and `TaxEstimationApi` (`invoicing`) used during billing runs. Verified by [`LiveSpendServicesAndQa5ReconciliationTest`](../../src/test/java/com/meterflow/LiveSpendServicesAndQa5ReconciliationTest.java), equivalent closed-period usage produces **0.0000% deviation** (`3220.00 BDT` exclusive / `2800.00 BDT` inclusive) between cached live estimates and generated invoices while tagging responses clearly as mutable `ESTIMATE` views.
