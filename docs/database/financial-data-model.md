# Financial Domain Design & Invariants

This document defines MeterFlow's monetary computation architecture, `Money` value object contract, precision and rounding policy, immutable invoice lifecycle, financial invariants, and independent reference recomputation methodology.

---

## 1. `Money` Value Object Design

Every monetary value in MeterFlow is represented by an immutable `Money` domain value object in `com.meterflow.shared.domain`. Floating-point types (`double`, `float`) are prohibited across all financial, quantity, and rate fields (verified by ArchUnit).

### Conceptual Java Contract
```java
// Conceptual Phase 0 Specification — Not implemented in Phase 0
public final class Money implements Comparable<Money> {
    private final BigDecimal amount;   // Normalized to currency scale (2 for BDT, USD)
    private final CurrencyCode currency; // Enum: BDT, USD (wraps java.util.Currency)

    // Factory methods:
    // Money.of(BigDecimal rawAmount, CurrencyCode currency) -> rounds via HALF_EVEN to currency scale
    // Money.zero(CurrencyCode currency)

    // Operations (all immutable; return new Money instance):
    public Money add(Money other);             // Validates currency compatibility
    public Money subtract(Money other);        // Validates currency compatibility
    public Money multiply(BigDecimal factor);  // Computes in DECIMAL128, rounds once via HALF_EVEN
    public Money round();                      // Explicit normalization to currency.minorUnitScale()
    public void validateCurrencyCompatibility(Money other); // Throws CurrencyMismatchException
    @Override public int compareTo(Money other); // Validates currency compatibility first
}
```

### Currency-Specific Precision Policy

| Currency | ISO 4217 Code | Minor Unit | Monetary Scale | Storage Column Type |
|---|---|---|---|---|
| **Bangladeshi Taka** | `BDT` | Paisa (`1/100`) | `2` decimal places | `NUMERIC(19, 4)` (totals/ledgers), `NUMERIC(19, 6)` (unit prices) |
| **US Dollar** | `USD` | Cent (`1/100`) | `2` decimal places | `NUMERIC(19, 4)` (totals/ledgers), `NUMERIC(19, 6)` (unit prices) |

- **One Currency Per Subscription & Account**: A `PricingPlan` declares one immutable currency (`BDT` or `USD`). Subscriptions, `Invoice`s, `CreditAccount`s, `CreditNote`s, and `Payment`s bind to that currency. Cross-currency arithmetic throws `CurrencyMismatchException` (`422 Unprocessable Entity` / `500` internal invariant failure).

---

## 2. Why `BigDecimal`, Rounding Policy & Cumulative Error Prevention

1. **Why `BigDecimal` is Mandatory**: Binary floating-point (`IEEE 754 double`) cannot represent decimal fractions like `0.10`, `0.01`, or `1.15` tax rates without representation drift (e.g., `0.1 + 0.2 = 0.30000000000000004`), which violates QA1's exact last-paisa requirement across 1,000,000 events.
2. **High-Precision Intermediate Arithmetic (`MathContext.DECIMAL128`)**:
   - All intermediate calculations — graduated tier unit multiplications, package divisions, proration ratios ($T_{\text{remaining}} / T_{\text{total}}$), and tax percentages — execute in **`MathContext.DECIMAL128`** (34 significant decimal digits) with **zero intermediate rounding**.
3. **Single-Point Boundary Rounding (`RoundingMode.HALF_EVEN`)**:
   - **When rounding occurs**:
     1. Once per `ChargeResult` / `InvoiceLine` when converting intermediate `BigDecimal` into `Money` (scale `2`).
     2. Once per `ProrationCalculator` credit or charge line.
     3. Once per `Invoice` tax calculation over the aggregated taxable subtotal (`taxableSubtotal * taxRate / 100`).
     4. Once per `MinimumCommitment` top-up calculation (`max(0, minimumAmount - subtotalBeforeCommitment)`).
   - **Why `HALF_EVEN` (Banker's Rounding)**: Rounds half-way ties (`.xx5`) toward the nearest even digit, eliminating systematic upward bias (`HALF_UP`) or downward truncation bias (`DOWN`) across millions of line calculations.
4. **Avoiding Cumulative Rounding Errors**:
   - **Rule A (Sum-then-Round inside a Line)**: Within a `GRADUATED_TIER` charge spanning 4 tiers at fractional unit prices (`$0.000250`), tier subtotals accumulate at `DECIMAL128` full precision (`16`+ decimal places) and round **once** to `Money` scale `2` at the line boundary (storing both the unrounded intermediate in `calculation_breakdown` JSONB and the rounded `line_amount`).
   - **Rule B (Invoice-Level Tax Rounding)**: Tax is computed once on `taxableSubtotal` (`SUM(taxable line_amounts)`) rather than rounding tax independently on 20 small usage lines and summing the rounded taxes — preventing multi-line penny drift.
   - **Rule C (Strict Reconciliation Identity)**: Because `subtotal_amount` equals the sum of already-rounded `invoice_lines.line_amount` values, and `tax_amount` is added after single rounding, `invoice.gross_total_amount == SUM(lines) + tax_amount` holds identically to the last paisa/cent!

---

## 3. Financial Invariants

Every financial state transition enforces the following hard domain and database invariants:

1. **Invoice Line Invariant**:
   $$\text{invoice\_line.line\_amount} = \text{roundHalfEven}(\text{calculatorResult},\ 2)$$
   $$\text{invoice.subtotal\_amount} = \sum_{i} \text{invoice\_line}_i.\text{line\_amount}$$
2. **Tax Invariant**:
   $$\text{invoice.tax\_amount} = \text{roundHalfEven}\left(\text{taxable\_subtotal} \times \frac{\text{tax\_rate\_snapshot}}{100},\ 2\right)$$
   $$\text{invoice.gross\_total\_amount} = \text{invoice.subtotal\_amount} + \text{invoice.tax\_amount}$$
3. **Credit Application Invariant**:
   $$0 \le \text{invoice.credit\_applied\_amount} \le \text{invoice.gross\_total\_amount}$$
   $$\text{invoice.amount\_due} = \text{invoice.gross\_total\_amount} - \text{invoice.credit\_applied\_amount} \ge 0$$
4. **Credit Account Ledger Invariant**:
   - `credit_accounts.balance_amount >= 0` (enforced by PostgreSQL `CHECK (balance_amount >= 0)`).
   - At all times for any `CreditAccount`:
     $$\text{credit\_accounts.balance\_amount} = \sum \text{credit\_transactions.signed\_amount}$$
5. **Credit Note & Adjustment Invariant**:
   - `credit_notes.total_amount == credit_notes.amount + credit_notes.tax_amount > 0`.
   - Cumulative issued `CreditNote` totals against an invoice must not exceed `invoice.gross_total_amount` (preventing unauthorized over-refunds).
   - Issuing a `CreditNote` never alters `invoices.subtotal_amount`, `tax_amount`, or `gross_total_amount`.
6. **Currency Consistency Invariant**:
   - `customer.default_currency == subscription.currency == pricing_plan.currency == invoice.currency == credit_account.currency == payment.currency` (enforced on subscription creation, plan migration, credit application, and billing).

---

## 4. Immutable Invoice Lifecycle

```mermaid
stateDiagram-v2
    [*] --> DRAFT : BillingRun computes lines & totals
    DRAFT --> DRAFT : Recompute during dry-run/preview
    DRAFT --> FINALIZED : BillingRun finalizes (credit applied, invoice_number locked, finalized_at set)
    FINALIZED --> [*] : IMMUTABLE FINANCIAL RECORD
```

- **Finalized Invoices Are Strictly Immutable**: Once `invoices.status == 'FINALIZED'`:
  - `invoice_lines`, `subtotal_amount`, `tax_amount`, `gross_total_amount`, `credit_applied_amount`, `amount_due`, `currency`, and `tax_rate_snapshot` **cannot be updated or deleted** (enforced in application domain services AND optionally reinforced via a PostgreSQL `BEFORE UPDATE/DELETE` immutability trigger in Phase 7 for financial columns!).
  - Note: Only the operational `settlement_status` tracking (`UNPAID -> PAID`) or external payment receipts in `payments` reflects post-finalization cash collection without modifying any financial figure on the invoice itself.
- **Post-Finalization Corrections**:
  - Overcharges / disputes -> Issue an immutable `CreditNote` (which grants balance to `CreditAccount`).
  - Late events within 72h grace -> Record `UsageAdjustment` billed transparently on the **next** invoice.
  - Undercharges / manual adjustments -> Create `InvoiceAdjustment` billed on the next eligible invoice.

---

## 5. Independent Recomputation Design (QA1 Verification)

To prove QA1 accuracy without confirmation bias from potential bugs in `com.meterflow.catalogue.domain`, Phase 13 executes an **Independent Reference Calculator**:
1. **Complete Code Isolation**: Implemented outside the production `catalogue` package (e.g., an independent verification module/script using plain SQL + standalone Java/Python `BigDecimal` calculator reading raw configuration and `usage_events`).
2. **Inputs Read Directly From Source Tables**:
   - Raw `usage_events` (after deduplication on `(customer_id, idempotency_key)` and late-window classification).
   - Raw `metric_definitions` & `metric_filters`.
   - Raw `pricing_plan_versions`, `charge_definitions`, `pricing_tiers`, `free_allowances`, `minimum_commitments`, and `tax_rules`.
   - `subscription_changes` (proration timestamps) and `credit_transactions`.
3. **Verification Assertion**:
   - For every generated invoice across 1,000,000 events, `referenceSubtotal == invoice.subtotal_amount`, `referenceTax == invoice.tax_amount`, `referenceGross == invoice.gross_total_amount`, `referenceCreditApplied == invoice.credit_applied_amount`, and `referenceAmountDue == invoice.amount_due` must match with **exact `0.00` variance**.
