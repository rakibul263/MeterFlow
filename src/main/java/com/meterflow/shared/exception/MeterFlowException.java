package com.meterflow.shared.exception;

/**
 * Extensible base runtime exception for all MeterFlow module exceptions.
 */
public abstract class MeterFlowException extends RuntimeException {

    private final ErrorCode errorCode;

    protected MeterFlowException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    protected MeterFlowException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
