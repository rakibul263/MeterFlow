package com.meterflow.reporting.domain;

import com.meterflow.shared.exception.MeterFlowException;

public class ReportingException extends MeterFlowException {

    public ReportingException(ReportingErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
