package com.meterflow.livespend.domain;

import com.meterflow.shared.exception.MeterFlowException;

/**
 * Domain exception raised on budget, threshold, or live-spend estimation violations.
 */
public class LiveSpendException extends MeterFlowException {

    public LiveSpendException(LiveSpendErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public LiveSpendException(LiveSpendErrorCode errorCode, String message, Throwable cause) {
        super(errorCode, message, cause);
    }
}
