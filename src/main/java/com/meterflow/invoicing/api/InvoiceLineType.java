package com.meterflow.invoicing.api;

/**
 * Supported traceable line item categories on a MeterFlow invoice.
 */
public enum InvoiceLineType {
    RECURRING_FEE,
    USAGE_CHARGE,
    PRORATION_ADJUSTMENT,
    OTHER_CONFIGURED_CHARGE
}
