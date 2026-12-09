package com.meterflow.invoicing.api;

/**
 * Tax calculation method (tax added on top of net subtotal vs extracted from inclusive price).
 */
public enum TaxCalculationMode {
    EXCLUSIVE,
    INCLUSIVE
}
