package com.meterflow.credits.domain;

import com.meterflow.credits.api.CreditAccountStatus;
import org.springframework.stereotype.Component;

/**
 * Enforces credit account lifecycle state rules across {@code ACTIVE}, {@code FROZEN}, and {@code CLOSED}.
 */
@Component
public class CreditAccountStateMachine {

    public void assertCanAcceptTransaction(CreditAccountStatus status, boolean adminOverride) {
        if (status == CreditAccountStatus.CLOSED) {
            throw new CreditsException(
                    CreditsErrorCode.CREDIT_ACCOUNT_INVALID_STATE,
                    "Credit account is CLOSED and cannot accept new financial transactions."
            );
        }
        if (status == CreditAccountStatus.FROZEN && !adminOverride) {
            throw new CreditsException(
                    CreditsErrorCode.CREDIT_ACCOUNT_INVALID_STATE,
                    "Credit account is FROZEN; ordinary grants and invoice credit applications are disabled."
            );
        }
    }

    public void assertValidStatusTransition(CreditAccountStatus from, CreditAccountStatus to) {
        if (from == to) {
            throw new CreditsException(
                    CreditsErrorCode.CREDIT_ACCOUNT_INVALID_STATE,
                    "Credit account is already in status " + to + "."
            );
        }
        if (from == CreditAccountStatus.CLOSED) {
            throw new CreditsException(
                    CreditsErrorCode.CREDIT_ACCOUNT_INVALID_STATE,
                    "CLOSED credit account is terminal and cannot transition to " + to + "."
            );
        }
    }
}
