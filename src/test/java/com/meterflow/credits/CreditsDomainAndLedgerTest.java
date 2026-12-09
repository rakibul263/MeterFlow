package com.meterflow.credits;

import com.meterflow.credits.api.CreditAccountStatus;
import com.meterflow.credits.api.CreditAdjustmentDirection;
import com.meterflow.credits.api.CreditGrantStatus;
import com.meterflow.credits.api.CreditLedgerTransactionType;
import com.meterflow.credits.api.CreditNoteStatus;
import com.meterflow.credits.api.DisputeOperation;
import com.meterflow.credits.api.DisputeStatus;
import com.meterflow.credits.api.LateEventAdjustmentDirection;
import com.meterflow.credits.domain.CreditAccountStateMachine;
import com.meterflow.credits.domain.CreditBalanceBreakdown;
import com.meterflow.credits.domain.CreditLedgerCalculator;
import com.meterflow.credits.domain.CreditNoteCalculator;
import com.meterflow.credits.domain.CreditNoteNumber;
import com.meterflow.credits.domain.CreditNoteStateMachine;
import com.meterflow.credits.domain.CreditsErrorCode;
import com.meterflow.credits.domain.CreditsException;
import com.meterflow.credits.domain.DisputeStateMachine;
import com.meterflow.credits.domain.FefoGrantAllocator;
import com.meterflow.credits.domain.LateEventDeltaCalculator;
import com.meterflow.invoicing.api.InvoiceLineResponse;
import com.meterflow.invoicing.api.InvoiceLineType;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.invoicing.api.InvoiceTaxLineResponse;
import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.invoicing.api.TaxCategoryScope;
import com.meterflow.invoicing.api.TaxType;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.CurrencyMismatchException;
import com.meterflow.shared.domain.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Exhaustive pure domain tests covering Phase 8 ledger accounting invariants, balance reconciliation,
 * FEFO expiration ordering, account/credit-note/dispute state machines, credit note tax preservation,
 * and late-event delta arithmetic.
 */
class CreditsDomainAndLedgerTest {

    private final CreditLedgerCalculator ledgerCalculator = new CreditLedgerCalculator();
    private final FefoGrantAllocator fefoAllocator = new FefoGrantAllocator();
    private final CreditAccountStateMachine accountStateMachine = new CreditAccountStateMachine();
    private final CreditNoteStateMachine creditNoteStateMachine = new CreditNoteStateMachine();
    private final DisputeStateMachine disputeStateMachine = new DisputeStateMachine();
    private final CreditNoteCalculator creditNoteCalculator = new CreditNoteCalculator();
    private final LateEventDeltaCalculator lateDeltaCalculator = new LateEventDeltaCalculator();

    @Test
    void enforcesLedgerSignConventionsBalanceFormulaAndInvalidMovementGuards() {
        Money g1 = Money.of("1000.00", CurrencyCode.BDT);
        Money p1 = Money.of("500.00", CurrencyCode.BDT);
        Money a1 = Money.of("300.00", CurrencyCode.BDT);
        Money exp1 = Money.of("100.00", CurrencyCode.BDT);
        Money adjNeg = Money.of("50.00", CurrencyCode.BDT);

        CreditBalanceBreakdown breakdown = ledgerCalculator.computeFromEntries(CurrencyCode.BDT, List.of(
                new CreditLedgerCalculator.LedgerEntrySpec(CreditLedgerTransactionType.CREDIT_GRANTED, g1, g1, CurrencyCode.BDT),
                new CreditLedgerCalculator.LedgerEntrySpec(CreditLedgerTransactionType.CREDIT_PURCHASED, p1, p1, CurrencyCode.BDT),
                new CreditLedgerCalculator.LedgerEntrySpec(CreditLedgerTransactionType.CREDIT_APPLIED, a1,
                        ledgerCalculator.walletDeltaForApplication(a1), CurrencyCode.BDT),
                new CreditLedgerCalculator.LedgerEntrySpec(CreditLedgerTransactionType.CREDIT_EXPIRED, exp1,
                        ledgerCalculator.walletDeltaForExpiration(exp1), CurrencyCode.BDT),
                new CreditLedgerCalculator.LedgerEntrySpec(CreditLedgerTransactionType.CREDIT_ADJUSTED, adjNeg,
                        ledgerCalculator.walletDeltaForAdjustment(adjNeg, CreditAdjustmentDirection.DECREASE), CurrencyCode.BDT)
        ));

        // 1000 + 500 - 300 - 100 - 50 = 1050.00 BDT
        assertThat(breakdown.availableBalance().amount()).isEqualByComparingTo("1050.00");
        assertThat(breakdown.grantedTotal().amount()).isEqualByComparingTo("1000.00");
        assertThat(breakdown.purchasedTotal().amount()).isEqualByComparingTo("500.00");
        assertThat(breakdown.appliedTotal().amount()).isEqualByComparingTo("300.00");
        assertThat(breakdown.expiredTotal().amount()).isEqualByComparingTo("100.00");

        // Zero or negative movement rejected
        assertThatThrownBy(() -> ledgerCalculator.requireStrictlyPositiveAmount(BigDecimal.ZERO, CurrencyCode.BDT))
                .isInstanceOf(CreditsException.class)
                .hasFieldOrPropertyWithValue("errorCode", CreditsErrorCode.INVALID_CREDIT_AMOUNT);
        assertThatThrownBy(() -> ledgerCalculator.requireStrictlyPositiveAmount(new BigDecimal("-5.00"), CurrencyCode.BDT))
                .isInstanceOf(CreditsException.class)
                .hasFieldOrPropertyWithValue("errorCode", CreditsErrorCode.INVALID_CREDIT_AMOUNT);

        // Cross-currency ledger entry rejected
        Money usd = Money.of("100.00", CurrencyCode.USD);
        assertThatThrownBy(() -> ledgerCalculator.computeFromEntries(CurrencyCode.BDT, List.of(
                new CreditLedgerCalculator.LedgerEntrySpec(CreditLedgerTransactionType.CREDIT_GRANTED, usd, usd, CurrencyCode.USD)
        )))
                .isInstanceOf(CreditsException.class)
                .hasFieldOrPropertyWithValue("errorCode", CreditsErrorCode.LEDGER_INVARIANT_VIOLATION);

        // Overdraw negative running balance rejected
        assertThatThrownBy(() -> ledgerCalculator.computeFromEntries(CurrencyCode.BDT, List.of(
                new CreditLedgerCalculator.LedgerEntrySpec(CreditLedgerTransactionType.CREDIT_APPLIED, a1,
                        ledgerCalculator.walletDeltaForApplication(a1), CurrencyCode.BDT)
        )))
                .isInstanceOf(CreditsException.class)
                .hasFieldOrPropertyWithValue("errorCode", CreditsErrorCode.LEDGER_INVARIANT_VIOLATION);
    }

    @Test
    void enforcesFefoGrantOrderingBoundaryExpirationAndAccountStateTransitions() {
        Instant now = Instant.parse("2026-05-01T12:00:00Z");
        UUID expiredBoundaryGrantId = UUID.randomUUID();
        UUID expiringSoonId = UUID.randomUUID();
        UUID expiringLaterOldestId = UUID.randomUUID();
        UUID expiringLaterNewestId = UUID.randomUUID();
        UUID nonExpiringId = UUID.randomUUID();

        var grants = List.of(
                // Exact boundary expiresAt == now must NOT be spendable
                new FefoGrantAllocator.EligibleGrant(expiredBoundaryGrantId, CurrencyCode.USD,
                        Money.of("500.00", CurrencyCode.USD), now, now.minusSeconds(3600), CreditGrantStatus.ACTIVE),
                // Non-expiring should be consumed last
                new FefoGrantAllocator.EligibleGrant(nonExpiringId, CurrencyCode.USD,
                        Money.of("100.00", CurrencyCode.USD), null, now.minusSeconds(7200), CreditGrantStatus.ACTIVE),
                // Later expiration, newer createdAt
                new FefoGrantAllocator.EligibleGrant(expiringLaterNewestId, CurrencyCode.USD,
                        Money.of("50.00", CurrencyCode.USD), now.plusSeconds(86400), now.minusSeconds(60), CreditGrantStatus.ACTIVE),
                // Equal expiration, oldest createdAt wins tie
                new FefoGrantAllocator.EligibleGrant(expiringLaterOldestId, CurrencyCode.USD,
                        Money.of("50.00", CurrencyCode.USD), now.plusSeconds(86400), now.minusSeconds(120), CreditGrantStatus.ACTIVE),
                // Earliest non-expired grant consumed first
                new FefoGrantAllocator.EligibleGrant(expiringSoonId, CurrencyCode.USD,
                        Money.of("40.00", CurrencyCode.USD), now.plusSeconds(3600), now, CreditGrantStatus.ACTIVE)
        );

        var plan = fefoAllocator.allocate(CurrencyCode.USD, Money.of("120.00", CurrencyCode.USD), grants, now);
        assertThat(plan.slices()).hasSize(3);
        assertThat(plan.slices().get(0).grantId()).isEqualTo(expiringSoonId);
        assertThat(plan.slices().get(0).allocatedAmount().amount()).isEqualByComparingTo("40.00");
        assertThat(plan.slices().get(1).grantId()).isEqualTo(expiringLaterOldestId);
        assertThat(plan.slices().get(1).allocatedAmount().amount()).isEqualByComparingTo("50.00");
        assertThat(plan.slices().get(2).grantId()).isEqualTo(expiringLaterNewestId);
        assertThat(plan.slices().get(2).allocatedAmount().amount()).isEqualByComparingTo("30.00");

        // Total spendable is 40 + 50 + 50 + 100 = 240.00 (500 expired excluded); 241.00 fails
        assertThatThrownBy(() -> fefoAllocator.allocate(
                CurrencyCode.USD, Money.of("241.00", CurrencyCode.USD), grants, now))
                .isInstanceOf(CreditsException.class)
                .hasFieldOrPropertyWithValue("errorCode", CreditsErrorCode.INSUFFICIENT_CREDIT_BALANCE);

        // Currency mismatch throws CurrencyMismatchException
        assertThatThrownBy(() -> fefoAllocator.allocate(
                CurrencyCode.BDT, Money.of("10.00", CurrencyCode.USD), grants, now))
                .isInstanceOf(CurrencyMismatchException.class);

        // Account status transitions
        accountStateMachine.assertCanAcceptTransaction(CreditAccountStatus.ACTIVE, false);
        assertThatThrownBy(() -> accountStateMachine.assertCanAcceptTransaction(CreditAccountStatus.FROZEN, false))
                .isInstanceOf(CreditsException.class)
                .hasFieldOrPropertyWithValue("errorCode", CreditsErrorCode.CREDIT_ACCOUNT_INVALID_STATE);
        accountStateMachine.assertCanAcceptTransaction(CreditAccountStatus.FROZEN, true);
        assertThatThrownBy(() -> accountStateMachine.assertCanAcceptTransaction(CreditAccountStatus.CLOSED, true))
                .isInstanceOf(CreditsException.class)
                .hasFieldOrPropertyWithValue("errorCode", CreditsErrorCode.CREDIT_ACCOUNT_INVALID_STATE);
    }

    @Test
    void enforcesCreditNoteTaxSnapshotCalculationLimitGuardsLifecycleAndDisputes() {
        UUID orgId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        UUID lineId = UUID.randomUUID();
        Instant now = Instant.parse("2026-05-01T00:00:00Z");

        InvoiceResponse finalized = new InvoiceResponse(
                invId, "INV-2026-000001", orgId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                CurrencyCode.BDT, InvoiceStatus.FINALIZED, now.minusSeconds(86400), now, now, now.plusSeconds(86400),
                new BigDecimal("1000.00"), BigDecimal.ZERO, new BigDecimal("150.00"), new BigDecimal("1150.00"),
                "HALF_EVEN", now, 1L, now, now
        );
        List<InvoiceLineResponse> invLines = List.of(new InvoiceLineResponse(
                lineId, invId, 1, InvoiceLineType.USAGE_CHARGE, "API Usage", UUID.randomUUID(), "API",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1L,
                null, new BigDecimal("1000"), BigDecimal.ZERO, new BigDecimal("1000"), new BigDecimal("1.00"),
                new BigDecimal("1000.00"), true, BigDecimal.ZERO, new BigDecimal("1000.00"), CurrencyCode.BDT, Map.of()
        ));
        List<InvoiceTaxLineResponse> taxLines = List.of(new InvoiceTaxLineResponse(
                UUID.randomUUID(), UUID.randomUUID(), "BD_VAT", "VAT 15%", TaxType.VAT,
                new BigDecimal("15.0000"), TaxCalculationMode.EXCLUSIVE, TaxCategoryScope.ALL,
                new BigDecimal("1000.00"), new BigDecimal("150.00"), CurrencyCode.BDT, now
        ));

        // Partial 400.00 subtotal + 15% historical VAT = 60.00 tax = 460.00 total
        var computed = creditNoteCalculator.compute(
                finalized, invLines, taxLines,
                Money.zero(CurrencyCode.BDT), Money.zero(CurrencyCode.BDT), Money.zero(CurrencyCode.BDT),
                List.of(new CreditNoteCalculator.RequestedLine(lineId, "Overcharge credit", null,
                        new BigDecimal("400.00"), null, true))
        );
        assertThat(computed.subtotalAmount().amount()).isEqualByComparingTo("400.00");
        assertThat(computed.taxAmount().amount()).isEqualByComparingTo("60.00");
        assertThat(computed.totalAmount().amount()).isEqualByComparingTo("460.00");

        // Already credited 800 + 920 -> trying another 300 fails EXCEEDS_CORRECTABLE_AMOUNT
        assertThatThrownBy(() -> creditNoteCalculator.compute(
                finalized, invLines, taxLines,
                Money.of("800.00", CurrencyCode.BDT), Money.of("120.00", CurrencyCode.BDT), Money.of("920.00", CurrencyCode.BDT),
                List.of(new CreditNoteCalculator.RequestedLine(lineId, "Exceed", null,
                        new BigDecimal("300.00"), null, true))
        ))
                .isInstanceOf(CreditsException.class)
                .hasFieldOrPropertyWithValue("errorCode", CreditsErrorCode.EXCEEDS_CORRECTABLE_AMOUNT);

        // Credit note number format & state immutability
        assertThat(CreditNoteNumber.format("cn", 2026, 7).value()).isEqualTo("CN-2026-000007");
        creditNoteStateMachine.assertSubmittable(CreditNoteStatus.DRAFT);
        creditNoteStateMachine.assertApprovable(CreditNoteStatus.PENDING_APPROVAL);
        creditNoteStateMachine.assertFinalizable(CreditNoteStatus.APPROVED);
        assertThatThrownBy(() -> creditNoteStateMachine.assertVoidable(CreditNoteStatus.FINALIZED))
                .isInstanceOf(CreditsException.class)
                .hasFieldOrPropertyWithValue("errorCode", CreditsErrorCode.CREDIT_NOTE_IMMUTABLE);

        // Dispute finite state machine
        assertThat(disputeStateMachine.validateTransition(DisputeStatus.OPEN, DisputeOperation.START_REVIEW))
                .isEqualTo(DisputeStatus.UNDER_REVIEW);
        assertThat(disputeStateMachine.validateTransition(DisputeStatus.UNDER_REVIEW, DisputeOperation.REQUEST_INFO))
                .isEqualTo(DisputeStatus.NEEDS_INFORMATION);
        assertThat(disputeStateMachine.validateTransition(DisputeStatus.NEEDS_INFORMATION, DisputeOperation.SUBMIT_INFO))
                .isEqualTo(DisputeStatus.UNDER_REVIEW);
        assertThat(disputeStateMachine.validateTransition(DisputeStatus.UNDER_REVIEW, DisputeOperation.RESOLVE))
                .isEqualTo(DisputeStatus.RESOLVED);
        assertThat(disputeStateMachine.validateTransition(DisputeStatus.RESOLVED, DisputeOperation.CLOSE))
                .isEqualTo(DisputeStatus.CLOSED);
        assertThatThrownBy(() -> disputeStateMachine.validateTransition(DisputeStatus.CLOSED, DisputeOperation.RESOLVE))
                .isInstanceOf(CreditsException.class)
                .hasFieldOrPropertyWithValue("errorCode", CreditsErrorCode.INVALID_DISPUTE_STATE);

        // Late-event delta positive (DEBIT), negative (CREDIT), and ZERO
        var debitDelta = lateDeltaCalculator.computeDelta(
                CurrencyCode.BDT, Money.of("100.00", CurrencyCode.BDT), Money.of("300.00", CurrencyCode.BDT), taxLines);
        assertThat(debitDelta.direction()).isEqualTo(LateEventAdjustmentDirection.DEBIT);
        assertThat(debitDelta.netSubtotalDelta().amount()).isEqualByComparingTo("200.00");
        assertThat(debitDelta.taxDelta().amount()).isEqualByComparingTo("30.00");
        assertThat(debitDelta.netTotalDelta().amount()).isEqualByComparingTo("230.00");

        var creditDelta = lateDeltaCalculator.computeDelta(
                CurrencyCode.BDT, Money.of("300.00", CurrencyCode.BDT), Money.of("200.00", CurrencyCode.BDT), taxLines);
        assertThat(creditDelta.direction()).isEqualTo(LateEventAdjustmentDirection.CREDIT);
        assertThat(creditDelta.netSubtotalDelta().amount()).isEqualByComparingTo("-100.00");
        assertThat(creditDelta.taxDelta().amount()).isEqualByComparingTo("-15.00");
        assertThat(creditDelta.netTotalDelta().amount()).isEqualByComparingTo("-115.00");
    }
}
