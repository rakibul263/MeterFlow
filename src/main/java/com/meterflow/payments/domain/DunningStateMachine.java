package com.meterflow.payments.domain;

import com.meterflow.payments.api.DunningState;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Explicit dunning lifecycle state machine enforcing deterministic PAST_DUE -> RETRYING -> SUSPENDED / RECOVERED flow.
 */
@Component
public class DunningStateMachine {

    private static final Map<DunningState, Set<DunningState>> ALLOWED;

    static {
        EnumMap<DunningState, Set<DunningState>> map = new EnumMap<>(DunningState.class);
        map.put(DunningState.PAST_DUE, EnumSet.of(
                DunningState.RETRYING, DunningState.SUSPENDED, DunningState.RECOVERED, DunningState.WRITTEN_OFF));
        map.put(DunningState.RETRYING, EnumSet.of(
                DunningState.PAST_DUE, DunningState.SUSPENDED, DunningState.RECOVERED, DunningState.WRITTEN_OFF));
        map.put(DunningState.SUSPENDED, EnumSet.of(
                DunningState.RECOVERED, DunningState.WRITTEN_OFF));
        map.put(DunningState.RECOVERED, EnumSet.noneOf(DunningState.class));
        map.put(DunningState.WRITTEN_OFF, EnumSet.noneOf(DunningState.class));
        ALLOWED = Map.copyOf(map);
    }

    public void assertTransitionAllowed(DunningState from, DunningState to) {
        if (from == null || to == null) {
            throw new PaymentException(
                    PaymentErrorCode.INVALID_STATE_TRANSITION,
                    "Both source and target dunning states are required."
            );
        }
        if (!ALLOWED.getOrDefault(from, Set.of()).contains(to)) {
            throw new PaymentException(
                    PaymentErrorCode.INVALID_STATE_TRANSITION,
                    "Dunning record cannot transition from " + from + " to " + to + "."
            );
        }
    }
}
