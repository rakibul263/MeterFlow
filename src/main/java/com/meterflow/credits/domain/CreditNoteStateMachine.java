package com.meterflow.credits.domain;

import com.meterflow.credits.api.CreditNoteStatus;
import org.springframework.stereotype.Component;

/**
 * Enforces credit note lifecycle transitions and strict {@code FINALIZED} immutability.
 */
@Component
public class CreditNoteStateMachine {

    public void assertSubmittable(CreditNoteStatus current) {
        assertNotFinalized(current);
        if (current != CreditNoteStatus.DRAFT) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_CREDIT_NOTE_STATE,
                    "Only DRAFT credit notes can be submitted for approval (current: " + current + ")."
            );
        }
    }

    public void assertApprovable(CreditNoteStatus current) {
        assertNotFinalized(current);
        if (current != CreditNoteStatus.DRAFT && current != CreditNoteStatus.PENDING_APPROVAL) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_CREDIT_NOTE_STATE,
                    "Only DRAFT or PENDING_APPROVAL credit notes can be approved (current: " + current + ")."
            );
        }
    }

    public void assertFinalizable(CreditNoteStatus current) {
        if (current == CreditNoteStatus.FINALIZED) {
            throw new CreditsException(
                    CreditsErrorCode.CREDIT_NOTE_IMMUTABLE,
                    "Credit note is already FINALIZED and cannot be re-finalized or modified."
            );
        }
        if (current != CreditNoteStatus.APPROVED) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_CREDIT_NOTE_STATE,
                    "Credit note must be APPROVED prior to finalization (current: " + current + ")."
            );
        }
    }

    public void assertVoidable(CreditNoteStatus current) {
        assertNotFinalized(current);
        if (current == CreditNoteStatus.VOIDED) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_CREDIT_NOTE_STATE,
                    "Credit note is already VOIDED."
            );
        }
    }

    public void assertFinalizedForSettlementOrReversal(CreditNoteStatus current) {
        if (current != CreditNoteStatus.FINALIZED) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_CREDIT_NOTE_STATE,
                    "Credit note must be FINALIZED for reversal or refund recording (current: " + current + ")."
            );
        }
    }

    private void assertNotFinalized(CreditNoteStatus current) {
        if (current == CreditNoteStatus.FINALIZED) {
            throw new CreditsException(
                    CreditsErrorCode.CREDIT_NOTE_IMMUTABLE,
                    "Finalized credit note is immutable and cannot be modified."
            );
        }
    }
}
