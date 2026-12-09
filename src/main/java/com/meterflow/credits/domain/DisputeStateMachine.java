package com.meterflow.credits.domain;

import com.meterflow.credits.api.DisputeOperation;
import com.meterflow.credits.api.DisputeStatus;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic finite state machine guarding billing dispute transitions.
 */
@Component
public class DisputeStateMachine {

    private static final Map<DisputeStatus, Set<DisputeOperation>> ALLOWED_OPS;
    private static final Map<DisputeOperation, DisputeStatus> TARGET_STATES;

    static {
        EnumMap<DisputeStatus, Set<DisputeOperation>> ops = new EnumMap<>(DisputeStatus.class);
        ops.put(DisputeStatus.OPEN, EnumSet.of(
                DisputeOperation.START_REVIEW,
                DisputeOperation.REQUEST_INFO,
                DisputeOperation.RESOLVE,
                DisputeOperation.REJECT
        ));
        ops.put(DisputeStatus.UNDER_REVIEW, EnumSet.of(
                DisputeOperation.REQUEST_INFO,
                DisputeOperation.RESOLVE,
                DisputeOperation.REJECT
        ));
        ops.put(DisputeStatus.NEEDS_INFORMATION, EnumSet.of(
                DisputeOperation.SUBMIT_INFO,
                DisputeOperation.START_REVIEW,
                DisputeOperation.RESOLVE,
                DisputeOperation.REJECT
        ));
        ops.put(DisputeStatus.RESOLVED, EnumSet.of(DisputeOperation.CLOSE));
        ops.put(DisputeStatus.REJECTED, EnumSet.of(DisputeOperation.CLOSE));
        ops.put(DisputeStatus.CLOSED, EnumSet.noneOf(DisputeOperation.class));
        ALLOWED_OPS = Map.copyOf(ops);

        EnumMap<DisputeOperation, DisputeStatus> targets = new EnumMap<>(DisputeOperation.class);
        targets.put(DisputeOperation.START_REVIEW, DisputeStatus.UNDER_REVIEW);
        targets.put(DisputeOperation.REQUEST_INFO, DisputeStatus.NEEDS_INFORMATION);
        targets.put(DisputeOperation.SUBMIT_INFO, DisputeStatus.UNDER_REVIEW);
        targets.put(DisputeOperation.RESOLVE, DisputeStatus.RESOLVED);
        targets.put(DisputeOperation.REJECT, DisputeStatus.REJECTED);
        targets.put(DisputeOperation.CLOSE, DisputeStatus.CLOSED);
        TARGET_STATES = Map.copyOf(targets);
    }

    public DisputeStatus validateTransition(DisputeStatus current, DisputeOperation operation) {
        if (!ALLOWED_OPS.getOrDefault(current, Set.of()).contains(operation)) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_DISPUTE_STATE,
                    "Dispute operation " + operation + " is not permitted from status " + current + "."
            );
        }
        return TARGET_STATES.get(operation);
    }
}
