package com.meterflow.payments.api;

public enum PaymentAttemptTriggerSource {
    INITIAL,
    MANUAL,
    DUNNING_DAY_1,
    DUNNING_DAY_3,
    DUNNING_DAY_7,
    MANUAL_REVIEW_RESOLUTION;

    public static PaymentAttemptTriggerSource forRetryDayOffset(int dayOffset) {
        return switch (dayOffset) {
            case 1 -> DUNNING_DAY_1;
            case 3 -> DUNNING_DAY_3;
            case 7 -> DUNNING_DAY_7;
            default -> MANUAL;
        };
    }
}
