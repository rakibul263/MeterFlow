package com.meterflow.payments.domain;

import com.meterflow.payments.api.PaymentStatus;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Explicit payment state machine rejecting invalid or regressive payment status transitions.
 */
@Component
public class PaymentStateMachine {

    private static final Map<PaymentStatus, Set<PaymentStatus>> ALLOWED;

    static {
        EnumMap<PaymentStatus, Set<PaymentStatus>> map = new EnumMap<>(PaymentStatus.class);
        map.put(PaymentStatus.PENDING, EnumSet.of(PaymentStatus.PROCESSING, PaymentStatus.CANCELLED));
        map.put(PaymentStatus.PROCESSING, EnumSet.of(
                PaymentStatus.SUCCEEDED, PaymentStatus.FAILED, PaymentStatus.REQUIRES_REVIEW));
        map.put(PaymentStatus.REQUIRES_REVIEW, EnumSet.of(
                PaymentStatus.SUCCEEDED, PaymentStatus.FAILED, PaymentStatus.CANCELLED));
        map.put(PaymentStatus.FAILED, EnumSet.of(PaymentStatus.PROCESSING));
        map.put(PaymentStatus.SUCCEEDED, EnumSet.noneOf(PaymentStatus.class));
        map.put(PaymentStatus.CANCELLED, EnumSet.noneOf(PaymentStatus.class));
        ALLOWED = Map.copyOf(map);
    }

    public void assertTransitionAllowed(PaymentStatus from, PaymentStatus to) {
        if (from == null || to == null) {
            throw new PaymentException(
                    PaymentErrorCode.INVALID_STATE_TRANSITION,
                    "Both source and target payment statuses are required."
            );
        }
        if (!ALLOWED.getOrDefault(from, Set.of()).contains(to)) {
            throw new PaymentException(
                    PaymentErrorCode.INVALID_STATE_TRANSITION,
                    "Payment cannot transition from " + from + " to " + to + "."
            );
        }
    }
}
