# Tax & VAT Engine Design (Phase 7)

## 1. Configurable Effective-Dated Tax Rules

Organization tax and VAT rules are stored in `tax_rules` ([TaxRuleEntity.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/infrastructure/persistence/TaxRuleEntity.java)) and managed cleanly via [TaxRuleService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/TaxRuleService.java):

- **Attributes**: `code` (`BD_VAT`, etc.), `name`, `taxType` (`VAT | GST | SALES_TAX | OTHER`), `ratePercent` (`NUMERIC(7,4)` bounded `[0, 100]`), `calculationMode` (`EXCLUSIVE | INCLUSIVE`), `appliesToCategory` (`ALL | RECURRING_FEE | USAGE_CHARGE | PRORATION_ADJUSTMENT | OTHER_CONFIGURED_CHARGE`), `priorityOrder`, `effectiveFrom`, optional `effectiveTo`, `active`.
- **Effective Date Selection**: Only active rules satisfying `effectiveFrom <= refTs && (effectiveTo == null || refTs < effectiveTo)` are evaluated (`refTs = period.effectivePeriodEnd()`).

---

## 2. Deterministic Tax Calculation ([TaxCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/domain/TaxCalculator.java))

```mermaid
flowchart TB
    L["InvoiceLineDraft list + CurrencyCode"] --> FILT["Filter active rules effective at refTs"]
    FILT --> ORDER["Sort priorityOrder ASC, code ASC, id ASC"]
    ORDER --> GUARD["Reject duplicate rule codes & mixed EXCLUSIVE/INCLUSIVE"]
    GUARD --> BASIS["Sum taxable line gross amounts per appliesToCategory"]
    BASIS --> MODE{"calculationMode"}
    MODE -- "EXCLUSIVE" --> EX["basis * ratePercent / 100 (DECIMAL128 -> HALF_EVEN 2)"]
    MODE -- "INCLUSIVE" --> IN["basis * ratePercent / (100 + ratePercent) (DECIMAL128 -> HALF_EVEN 2)"]
    EX --> SNAP["Emit immutable InvoiceTaxLineSpec snapshots"]
    IN --> SNAP
```

### Invariants & Edge Cases
- **No Double Taxation**: Multiple active rules sharing the same `code` at the reference instant fail cleanly with `422 INVALID_TAX_CONFIGURATION`.
- **Single-Point Tax Rounding (ADR-004)**: Tax computes once per category basis across matching `taxable = true` lines rather than rounding every micro usage line independently.
- **Negative Taxable Basis Floor**: When a negative downgrade proration reduces matching taxable category subtotal `<= 0`, tax floors cleanly at `0.00` (enforcing `chk_itl_tax_non_neg`).
- **Historical Rule Immutability**: Updating a `TaxRuleEntity` (`PUT /api/v1/tax-rules/{id}`) affects only future draft calculations; finalized invoices keep immutable snapshots inside `invoice_tax_lines`.
