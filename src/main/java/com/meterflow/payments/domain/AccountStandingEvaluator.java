package com.meterflow.payments.domain;

import com.meterflow.payments.api.CustomerPaymentAccountStatus;
import com.meterflow.payments.api.DunningState;
import org.springframework.stereotype.Component;

import java.util.Collection;

/**
 * Pure policy evaluating customer payment standing and conservative reactivation eligibility.
 * Prevents reactivation when any unresolved dunning record or manual hold remains active.
 */
@Component
public class AccountStandingEvaluator {

    public CustomerPaymentAccountStatus evaluateTargetStatus(
            boolean manualSuspensionHold,
            Collection<DunningState> openDunningStates
    ) {
        if (manualSuspensionHold) {
            return CustomerPaymentAccountStatus.SUSPENDED;
        }
        if (openDunningStates != null) {
            boolean hasSuspended = openDunningStates.stream().anyMatch(s -> s == DunningState.SUSPENDED);
            if (hasSuspended) {
                return CustomerPaymentAccountStatus.SUSPENDED;
            }
            boolean hasPastDue = openDunningStates.stream()
                    .anyMatch(s -> s == DunningState.PAST_DUE || s == DunningState.RETRYING);
            if (hasPastDue) {
                return CustomerPaymentAccountStatus.PAST_DUE;
            }
        }
        return CustomerPaymentAccountStatus.ACTIVE;
    }

    public boolean isEligibleForFullReactivation(
            boolean manualSuspensionHold,
            Collection<DunningState> remainingOpenDunningStates
    ) {
        return evaluateTargetStatus(manualSuspensionHold, remainingOpenDunningStates)
                == CustomerPaymentAccountStatus.ACTIVE;
    }
}
