package com.meterflow.subscription.domain;

import com.meterflow.shared.exception.MeterFlowException;

/**
 * Domain/application exception for invalid subscription lifecycle or proration operations.
 */
public class SubscriptionException extends MeterFlowException {

    public SubscriptionException(SubscriptionErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
