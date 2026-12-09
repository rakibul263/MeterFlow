package com.meterflow.invoicing.api;

/**
 * Lifecycle states of an invoice aggregate.
 */
public enum InvoiceStatus {
    DRAFT,
    FINALIZED,
    VOIDED
}
