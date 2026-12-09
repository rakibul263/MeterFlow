package com.meterflow.webhook.domain;

import com.meterflow.shared.exception.MeterFlowException;

public class WebhookException extends MeterFlowException {

    public WebhookException(WebhookErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public WebhookException(WebhookErrorCode errorCode, String message, Throwable cause) {
        super(errorCode, message, cause);
    }
}
