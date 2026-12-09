package com.meterflow.simulation.domain;

import com.meterflow.shared.exception.MeterFlowException;

public class SimulationException extends MeterFlowException {

    public SimulationException(SimulationErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public SimulationException(SimulationErrorCode errorCode, String message, Throwable cause) {
        super(errorCode, message, cause);
    }
}
