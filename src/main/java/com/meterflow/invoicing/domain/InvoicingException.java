package com.meterflow.invoicing.domain;

import com.meterflow.shared.exception.MeterFlowException;

/**
 * Domain exception raised by invoicing, tax calculation, and billing run rules.
 */
public class InvoicingException extends MeterFlowException {

    public InvoicingException(InvoicingErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public InvoicingException(InvoicingErrorCode errorCode, String message, Throwable cause) {
        super(errorCode, message, cause);
    }
}
