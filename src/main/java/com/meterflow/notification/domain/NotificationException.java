package com.meterflow.notification.domain;

import com.meterflow.shared.exception.MeterFlowException;

public class NotificationException extends MeterFlowException {

    public NotificationException(NotificationErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
