package com.meterflow.customer.domain;

import com.meterflow.shared.exception.MeterFlowException;

/**
 * Domain exception raised by the customer module.
 */
public class CustomerException extends MeterFlowException {

    public CustomerException(CustomerErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
