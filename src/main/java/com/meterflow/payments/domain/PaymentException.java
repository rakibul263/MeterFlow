package com.meterflow.payments.domain;

import com.meterflow.shared.exception.MeterFlowException;

public class PaymentException extends MeterFlowException {

    public PaymentException(PaymentErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public PaymentException(PaymentErrorCode errorCode, String message, Throwable cause) {
        super(errorCode, message, cause);
    }
}
