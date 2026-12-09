# Invoice Domain Model & Financial Invariants (Phase 7)

## 1. Domain Value Objects & Patterns (`com.meterflow.invoicing.domain`)

- **`InvoiceId` & `InvoiceNumber`**: Immutable domain identifiers (`INV-YYYY-000001` allocated strictly upon finalization).
- **`BillingPeriod`**: Enforces UTC half-open interval `[startInclusive, endExclusive)` with `endExclusive.isAfter(startInclusive)`.
- **`InvoiceTotals`**: Enforces non-negative `discountTotal` and `taxTotal`, uniform currency (`BDT` or `USD`), and exact identity `grandTotal == subtotal - discountTotal + taxTotal`.
- **`InvoiceDraft` (Builder Pattern)**: Constructs validated drafts atomically inside `.build()`, reconciling `sum(lines.netAmount) == totals.subtotal()` and `sum(taxLines.taxAmount) == totals.taxTotal()` prior to persistence.
- **`InvoiceTraceVisitor` (Visitor Pattern)**: Converts `BillingPeriod`, `PricingCalculationTraceResponse`, lines, tax lines, and totals into an immutable JSON trace map without coupling calculation math to serialization.

---

## 2. Invoice Lifecycle State Machine ([InvoiceStateMachine.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/domain/InvoiceStateMachine.java))

```mermaid
stateDiagram-v2
    [*] --> DRAFT : Billing run creates periodic draft
    DRAFT --> DRAFT : Recalculate draft lines & tax
    DRAFT --> FINALIZED : Finalize (assigns number, locks & publishes event)
    DRAFT --> VOIDED : Void unfinalized draft
    FINALIZED --> [*] : IMMUTABLE (DB triggers + state machine block edits)
    VOIDED --> [*]
```

### Enforced Immutability Guarantees
1. **Domain Layer**: `InvoiceStateMachine.assertFinalizable` and `assertRecalculatable` reject any modification on `FINALIZED` invoices with `409 INVOICE_IMMUTABLE` (logging `OPERATION_FAILED` in `REQUIRES_NEW`).
2. **Database Layer (`V7`)**: PostgreSQL triggers `trg_invoices_immutable_finalized`, `trg_invoice_lines_immutable_finalized`, and `trg_invoice_tax_lines_immutable_finalized` abort any `UPDATE`, `INSERT`, or `DELETE` touching a `FINALIZED` invoice or its lines/tax snapshots.

---

## 3. Core Financial Invariants

1. Single currency (`BDT` or `USD`) across subscription, pricing plan version, pricing calculation, proration adjustments, tax rules, invoice header, lines, and tax lines.
2. Zero `double` or `float` arithmetic (`MathContext.DECIMAL128` intermediates + single `HALF_EVEN` scale-2 rounding via `Money`).
3. Explicit negative `PRORATION_ADJUSTMENT` net credit support (`netAmount` preserved with negative sign rather than discarded or inverted).
4. `uq_invoice_active_sub_period (subscription_id, subscription_period_id) WHERE status IN ('DRAFT', 'FINALIZED')` guarantees at most one active periodic invoice per subscription billing period.
5. `invoice_proration_consumptions` PK `proration_adjustment_id` guarantees a Phase 6 proration adjustment is consumed at most once.
6. Finalized invoices freeze exact `TaxRule` rate, mode, and effective timestamp snapshots inside `invoice_tax_lines`, immune to subsequent tax rule edits.
