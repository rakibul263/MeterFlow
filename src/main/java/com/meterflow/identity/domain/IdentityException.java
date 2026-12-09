package com.meterflow.identity.domain;

import com.meterflow.shared.exception.MeterFlowException;

/**
 * Domain exception raised by the identity module.
 */
public class IdentityException extends MeterFlowException {

    public IdentityException(IdentityErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
