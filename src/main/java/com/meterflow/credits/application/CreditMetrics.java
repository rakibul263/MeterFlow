package com.meterflow.credits.application;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Bounded-cardinality Micrometer metrics tracking credit accounts, ledger operations,
 * credit notes, disputes, correction approvals, expirations, reversals, and late adjustments.
 */
@Component
public class CreditMetrics {

    private final Counter accountsCreated;
    private final Counter creditsGranted;
    private final Counter creditsPurchased;
    private final Counter creditsApplied;
    private final Counter applicationFailures;
    private final Counter creditsExpired;
    private final Counter creditsReversed;
    private final Counter creditNotesRequested;
    private final Counter creditNotesFinalized;
    private final Counter disputesOpened;
    private final Counter disputesResolved;
    private final Counter correctionsApproved;
    private final Counter correctionFailures;
    private final Counter lateAdjustmentsGenerated;
    private final Counter reconciliationMismatches;

    public CreditMetrics(MeterRegistry registry) {
        this.accountsCreated = Counter.builder("meterflow.credits.accounts.created")
                .description("Count of credit accounts initialized")
                .register(registry);
        this.creditsGranted = Counter.builder("meterflow.credits.granted.count")
                .description("Count of administrative credit grants")
                .register(registry);
        this.creditsPurchased = Counter.builder("meterflow.credits.purchased.count")
                .description("Count of externally confirmed prepaid funding records")
                .register(registry);
        this.creditsApplied = Counter.builder("meterflow.credits.applied.count")
                .description("Count of credit applications to finalized invoices")
                .register(registry);
        this.applicationFailures = Counter.builder("meterflow.credits.application.failures")
                .description("Count of failed credit application attempts")
                .register(registry);
        this.creditsExpired = Counter.builder("meterflow.credits.expired.count")
                .description("Count of credit grants expired")
                .register(registry);
        this.creditsReversed = Counter.builder("meterflow.credits.reversed.count")
                .description("Count of financial reversals executed")
                .register(registry);
        this.creditNotesRequested = Counter.builder("meterflow.credits.credit_notes.requested")
                .description("Count of credit notes created")
                .register(registry);
        this.creditNotesFinalized = Counter.builder("meterflow.credits.credit_notes.finalized")
                .description("Count of credit notes finalized")
                .register(registry);
        this.disputesOpened = Counter.builder("meterflow.credits.disputes.opened")
                .description("Count of billing disputes opened")
                .register(registry);
        this.disputesResolved = Counter.builder("meterflow.credits.disputes.resolved")
                .description("Count of billing disputes resolved or rejected")
                .register(registry);
        this.correctionsApproved = Counter.builder("meterflow.credits.corrections.approved")
                .description("Count of correction requests approved")
                .register(registry);
        this.correctionFailures = Counter.builder("meterflow.credits.corrections.failures")
                .description("Count of failed correction executions")
                .register(registry);
        this.lateAdjustmentsGenerated = Counter.builder("meterflow.credits.late_adjustments.generated")
                .description("Count of late-event adjustments generated")
                .register(registry);
        this.reconciliationMismatches = Counter.builder("meterflow.credits.ledger.reconciliation_mismatches")
                .description("Count of ledger-to-account reconciliation mismatches detected")
                .register(registry);
    }

    public void recordAccountCreated() { accountsCreated.increment(); }
    public void recordGranted() { creditsGranted.increment(); }
    public void recordPurchased() { creditsPurchased.increment(); }
    public void recordApplied() { creditsApplied.increment(); }
    public void recordApplicationFailure() { applicationFailures.increment(); }
    public void recordExpired() { creditsExpired.increment(); }
    public void recordReversed() { creditsReversed.increment(); }
    public void recordCreditNoteRequested() { creditNotesRequested.increment(); }
    public void recordCreditNoteFinalized() { creditNotesFinalized.increment(); }
    public void recordDisputeOpened() { disputesOpened.increment(); }
    public void recordDisputeResolved() { disputesResolved.increment(); }
    public void recordCorrectionApproved() { correctionsApproved.increment(); }
    public void recordCorrectionFailure() { correctionFailures.increment(); }
    public void recordLateAdjustmentGenerated() { lateAdjustmentsGenerated.increment(); }
    public void recordReconciliationMismatch() { reconciliationMismatches.increment(); }
}
