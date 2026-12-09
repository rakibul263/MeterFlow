package com.meterflow.payments.api;

public enum DunningState {
    PAST_DUE,
    RETRYING,
    SUSPENDED,
    RECOVERED,
    WRITTEN_OFF;

    public boolean isUnresolved() {
        return this == PAST_DUE || this == RETRYING || this == SUSPENDED;
    }
}
