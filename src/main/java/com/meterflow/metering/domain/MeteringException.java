package com.meterflow.metering.domain;

import com.meterflow.shared.exception.MeterFlowException;

/**
 * Domain exception raised by metric catalogue and usage ingestion workflows.
 */
public class MeteringException extends MeterFlowException {

    public MeteringException(MeteringErrorCode errorCode, String detail) {
        super(errorCode, detail);
    }
}

