package com.meterflow.credits.domain;

import com.meterflow.shared.exception.MeterFlowException;

/**
 * Domain exception raised on invariant, state transition, or validation violations inside Credits and Corrections.
 */
public class CreditsException extends MeterFlowException {

    public CreditsException(CreditsErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public CreditsException(CreditsErrorCode errorCode, String message, Throwable cause) {
        super(errorCode, message, cause);
    }
}
