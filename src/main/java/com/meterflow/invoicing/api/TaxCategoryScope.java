package com.meterflow.invoicing.api;

/**
 * Scope of invoice lines targeted by a tax rule.
 */
public enum TaxCategoryScope {
    ALL,
    RECURRING_FEE,
    USAGE_CHARGE,
    PRORATION_ADJUSTMENT,
    OTHER_CONFIGURED_CHARGE;

    public boolean matches(InvoiceLineType lineType) {
        if (this == ALL) {
            return true;
        }
        return this.name().equals(lineType.name());
    }
}
