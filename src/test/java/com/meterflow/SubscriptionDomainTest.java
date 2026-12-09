package com.meterflow;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.CurrencyMismatchException;
import com.meterflow.shared.domain.Money;
import com.meterflow.subscription.api.SubscriptionOperation;
import com.meterflow.subscription.api.SubscriptionStatus;
import com.meterflow.subscription.domain.BillingCycleAnchor;
import com.meterflow.subscription.domain.BillingPeriodCalculator;
import com.meterflow.subscription.domain.ProrationCalculator;
import com.meterflow.subscription.domain.SubscriptionErrorCode;
import com.meterflow.subscription.domain.SubscriptionException;
import com.meterflow.subscription.domain.SubscriptionPeriodWindow;
import com.meterflow.subscription.domain.SubscriptionStateMachine;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Exhaustive pure domain unit tests covering calendar billing cycle anchors,
 * short months, leap years, subscription state machine transitions, and exact proration math.
 */
class SubscriptionDomainTest {

    private final BillingPeriodCalculator periodCalculator = new BillingPeriodCalculator();
    private final SubscriptionStateMachine stateMachine = new SubscriptionStateMachine();
    private final ProrationCalculator prorationCalculator = new ProrationCalculator();

    @Test
    void preservesMonthlyBillingAnchorAcrossShortMonthsAndLeapYears() {
        // Jan 31 in leap year 2024 -> Feb 29 -> Mar 31 -> Apr 30 -> May 31
        Instant startLeap = Instant.parse("2024-01-31T14:30:00Z");
        BillingCycleAnchor leapAnchor = BillingCycleAnchor.fromInstant(startLeap);
        assertThat(leapAnchor.anchorDay()).isEqualTo(31);

        SubscriptionPeriodWindow p0 = periodCalculator.periodForIndex(leapAnchor, BillingCycle.MONTHLY, 0);
        SubscriptionPeriodWindow p1 = periodCalculator.periodForIndex(leapAnchor, BillingCycle.MONTHLY, 1);
        SubscriptionPeriodWindow p2 = periodCalculator.periodForIndex(leapAnchor, BillingCycle.MONTHLY, 2);
        SubscriptionPeriodWindow p3 = periodCalculator.periodForIndex(leapAnchor, BillingCycle.MONTHLY, 3);

        assertThat(p0.periodStart()).isEqualTo(Instant.parse("2024-01-31T14:30:00Z"));
        assertThat(p0.periodEnd()).isEqualTo(Instant.parse("2024-02-29T14:30:00Z"));
        assertThat(p1.periodStart()).isEqualTo(Instant.parse("2024-02-29T14:30:00Z"));
        assertThat(p1.periodEnd()).isEqualTo(Instant.parse("2024-03-31T14:30:00Z"));
        assertThat(p2.periodStart()).isEqualTo(Instant.parse("2024-03-31T14:30:00Z"));
        assertThat(p2.periodEnd()).isEqualTo(Instant.parse("2024-04-30T14:30:00Z"));
        assertThat(p3.periodStart()).isEqualTo(Instant.parse("2024-04-30T14:30:00Z"));
        assertThat(p3.periodEnd()).isEqualTo(Instant.parse("2024-05-31T14:30:00Z"));

        // Non-leap 2026: Jan 31 -> Feb 28 -> Mar 31
        BillingCycleAnchor nonLeapAnchor = BillingCycleAnchor.fromInstant(Instant.parse("2026-01-31T00:00:00Z"));
        SubscriptionPeriodWindow feb2026 = periodCalculator.periodForIndex(nonLeapAnchor, BillingCycle.MONTHLY, 0);
        SubscriptionPeriodWindow mar2026 = periodCalculator.nextPeriodAfter(
                nonLeapAnchor, BillingCycle.MONTHLY, feb2026.periodEnd());

        assertThat(feb2026.periodEnd()).isEqualTo(Instant.parse("2026-02-28T00:00:00Z"));
        assertThat(mar2026.periodStart()).isEqualTo(Instant.parse("2026-02-28T00:00:00Z"));
        assertThat(mar2026.periodEnd()).isEqualTo(Instant.parse("2026-03-31T00:00:00Z"));
    }

    @Test
    void preservesAnnualLeapDayAnchorAndComputesNextPeriodAfterWithoutTrialIndexDrift() {
        BillingCycleAnchor leapDayAnchor = BillingCycleAnchor.fromInstant(Instant.parse("2024-02-29T00:00:00Z"));
        SubscriptionPeriodWindow y0 = periodCalculator.periodForIndex(leapDayAnchor, BillingCycle.ANNUAL, 0);
        SubscriptionPeriodWindow y1 = periodCalculator.nextPeriodAfter(leapDayAnchor, BillingCycle.ANNUAL, y0.periodEnd());
        SubscriptionPeriodWindow y3 = periodCalculator.periodForIndex(leapDayAnchor, BillingCycle.ANNUAL, 3);
        SubscriptionPeriodWindow y4 = periodCalculator.periodForIndex(leapDayAnchor, BillingCycle.ANNUAL, 4);

        assertThat(y0.periodStart()).isEqualTo(Instant.parse("2024-02-29T00:00:00Z"));
        assertThat(y0.periodEnd()).isEqualTo(Instant.parse("2025-02-28T00:00:00Z"));
        assertThat(y1.periodStart()).isEqualTo(Instant.parse("2025-02-28T00:00:00Z"));
        assertThat(y1.periodEnd()).isEqualTo(Instant.parse("2026-02-28T00:00:00Z"));
        assertThat(y3.periodEnd()).isEqualTo(Instant.parse("2028-02-29T00:00:00Z"));
        assertThat(y4.periodStart()).isEqualTo(Instant.parse("2028-02-29T00:00:00Z"));
        assertThat(y4.periodEnd()).isEqualTo(Instant.parse("2029-02-28T00:00:00Z"));

        // Trial end calculation & invalid trial length check
        Instant trialEnd = periodCalculator.computeTrialEnd(Instant.parse("2026-02-20T12:00:00Z"), 14);
        assertThat(trialEnd).isEqualTo(Instant.parse("2026-03-06T12:00:00Z"));
        assertThatThrownBy(() -> periodCalculator.computeTrialEnd(Instant.now(), 0))
                .isInstanceOf(SubscriptionException.class)
                .satisfies(e -> assertThat(((SubscriptionException) e).getErrorCode())
                        .isEqualTo(SubscriptionErrorCode.INVALID_TRIAL_CONFIGURATION));
    }

    @Test
    void stateMachineEnforcesAllAllowedAndDisallowedLifecycleTransitions() {
        // PENDING transitions
        assertThat(stateMachine.validateTransition(SubscriptionStatus.PENDING, SubscriptionOperation.START_TRIAL))
                .isEqualTo(SubscriptionStatus.TRIALING);
        assertThat(stateMachine.validateTransition(SubscriptionStatus.PENDING, SubscriptionOperation.ACTIVATE))
                .isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(stateMachine.validateTransition(SubscriptionStatus.PENDING, SubscriptionOperation.CANCEL_IMMEDIATE))
                .isEqualTo(SubscriptionStatus.CANCELLED);
        assertInvalidTransition(SubscriptionStatus.PENDING, SubscriptionOperation.PAUSE);

        // TRIALING transitions
        assertThat(stateMachine.validateTransition(SubscriptionStatus.TRIALING, SubscriptionOperation.TRIAL_CONVERSION))
                .isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(stateMachine.validateTransition(SubscriptionStatus.TRIALING, SubscriptionOperation.TRIAL_EXPIRATION))
                .isEqualTo(SubscriptionStatus.EXPIRED);
        assertThat(stateMachine.validateTransition(SubscriptionStatus.TRIALING, SubscriptionOperation.CANCEL_IMMEDIATE))
                .isEqualTo(SubscriptionStatus.CANCELLED);
        assertInvalidTransition(SubscriptionStatus.TRIALING, SubscriptionOperation.PLAN_CHANGE);

        // ACTIVE transitions
        assertThat(stateMachine.validateTransition(SubscriptionStatus.ACTIVE, SubscriptionOperation.PAUSE))
                .isEqualTo(SubscriptionStatus.PAUSED);
        assertThat(stateMachine.validateTransition(SubscriptionStatus.ACTIVE, SubscriptionOperation.PLAN_CHANGE))
                .isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(stateMachine.validateTransition(SubscriptionStatus.ACTIVE, SubscriptionOperation.SCHEDULE_PLAN_CHANGE))
                .isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(stateMachine.validateTransition(SubscriptionStatus.ACTIVE, SubscriptionOperation.RENEW_PERIOD))
                .isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(stateMachine.validateTransition(SubscriptionStatus.ACTIVE, SubscriptionOperation.CANCEL_AT_PERIOD_END))
                .isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(stateMachine.validateTransition(SubscriptionStatus.ACTIVE, SubscriptionOperation.CANCEL_IMMEDIATE))
                .isEqualTo(SubscriptionStatus.CANCELLED);
        assertThat(stateMachine.validateTransition(SubscriptionStatus.ACTIVE, SubscriptionOperation.EXECUTE_SCHEDULED_CANCELLATION))
                .isEqualTo(SubscriptionStatus.CANCELLED);
        assertInvalidTransition(SubscriptionStatus.ACTIVE, SubscriptionOperation.RESUME);

        // PAUSED transitions
        assertThat(stateMachine.validateTransition(SubscriptionStatus.PAUSED, SubscriptionOperation.RESUME))
                .isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(stateMachine.validateTransition(SubscriptionStatus.PAUSED, SubscriptionOperation.CANCEL_IMMEDIATE))
                .isEqualTo(SubscriptionStatus.CANCELLED);
        assertInvalidTransition(SubscriptionStatus.PAUSED, SubscriptionOperation.PAUSE);
        assertInvalidTransition(SubscriptionStatus.PAUSED, SubscriptionOperation.PLAN_CHANGE);

        // Terminal CANCELLED & EXPIRED reject every operation
        for (SubscriptionOperation op : SubscriptionOperation.values()) {
            assertInvalidTransition(SubscriptionStatus.CANCELLED, op);
            assertInvalidTransition(SubscriptionStatus.EXPIRED, op);
        }
    }

    @Test
    void extractsOnlyProratableRecurringChargesFromPlanVersions() {
        PricingPlanVersionResponse plan = new PricingPlanVersionResponse(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "PRO", "Pro", 1, PricingPlanVersionStatus.PUBLISHED,
                BillingCycle.MONTHLY, CurrencyCode.BDT,
                Instant.now(), Instant.now(), null, null,
                List.of(
                        new PricingComponentResponse(
                                UUID.randomUUID(), 1, "Base Platform", null, BuiltInChargeTypes.FLAT_FEE,
                                null, null, true, false,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, new BigDecimal("500.00"), null, null, null, null, null, false, null),
                                List.of(), null, null),
                        new PricingComponentResponse(
                                UUID.randomUUID(), 2, "Setup Non-Proratable", null, BuiltInChargeTypes.FLAT_FEE,
                                null, null, false, false,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, new BigDecimal("999.00"), null, null, null, null, null, false, null),
                                List.of(), null, null),
                        new PricingComponentResponse(
                                UUID.randomUUID(), 3, "Seats", null, BuiltInChargeTypes.PER_SEAT,
                                null, null, true, false,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, null, null, null, null, null, new BigDecimal("250.00"), true, null),
                                List.of(), null, null),
                        new PricingComponentResponse(
                                UUID.randomUUID(), 4, "API Calls", null, BuiltInChargeTypes.PER_UNIT,
                                UUID.randomUUID(), "API_CALLS", true, false,
                                new ChargeConfigurationSpec(CurrencyCode.BDT, null, new BigDecimal("0.50"), null, null, null, null, false, null),
                                List.of(), null, null)
                )
        );

        Money recurringFor3Seats = prorationCalculator.extractRecurringAmount(plan, 3);
        // 500.00 + (3 * 250.00) = 1250.00 (ignores non-proratable 999.00 and PER_UNIT usage component)
        assertThat(recurringFor3Seats.amount()).isEqualByComparingTo("1250.00");
        assertThat(recurringFor3Seats.currency()).isEqualTo(CurrencyCode.BDT);

        assertThatThrownBy(() -> prorationCalculator.extractRecurringAmount(plan, 0))
                .isInstanceOf(SubscriptionException.class)
                .satisfies(e -> assertThat(((SubscriptionException) e).getErrorCode())
                        .isEqualTo(SubscriptionErrorCode.INVALID_SUBSCRIPTION_CHANGE));
    }

    @Test
    void computesExactMidCycleUpgradeDowngradeFullZeroAndHalfEvenRoundingProrations() {
        Instant pStart = Instant.parse("2026-04-01T00:00:00Z"); // 30-day April
        Instant pMid = Instant.parse("2026-04-16T00:00:00Z");   // exact 15 days remaining (0.5)
        Instant pEnd = Instant.parse("2026-05-01T00:00:00Z");

        // Midpoint upgrade 500.00 -> 1500.00 USD => unused 250.00, new 750.00, net +500.00
        var upgrade = prorationCalculator.calculate(
                Money.of("500.00", CurrencyCode.USD),
                Money.of("1500.00", CurrencyCode.USD),
                pStart, pEnd, pMid, pMid
        );
        assertThat(upgrade.prorationFraction()).isEqualByComparingTo("0.500000000000");
        assertThat(upgrade.unusedOldValue().amount()).isEqualByComparingTo("250.00");
        assertThat(upgrade.remainingNewValue().amount()).isEqualByComparingTo("750.00");
        assertThat(upgrade.netAdjustment().amount()).isEqualByComparingTo("500.00");
        assertThat(upgrade.roundingMode()).isEqualTo("HALF_EVEN");

        // Midpoint downgrade 1500.00 -> 500.00 => net -500.00
        var downgrade = prorationCalculator.calculate(
                Money.of("1500.00", CurrencyCode.USD),
                Money.of("500.00", CurrencyCode.USD),
                pStart, pEnd, pMid, pMid
        );
        assertThat(downgrade.netAdjustment().amount()).isEqualByComparingTo("-500.00");

        // Full period boundary (effectiveAt == periodStart => fraction 1.0)
        var full = prorationCalculator.calculate(
                Money.of("100.00", CurrencyCode.BDT),
                Money.of("300.00", CurrencyCode.BDT),
                pStart, pEnd, pStart, pStart
        );
        assertThat(full.prorationFraction()).isEqualByComparingTo("1");
        assertThat(full.netAdjustment().amount()).isEqualByComparingTo("200.00");

        // Boundary zero remaining duration (effectiveAt == periodEnd => fraction 0.0, net 0.00)
        var zeroRem = prorationCalculator.calculate(
                Money.of("100.00", CurrencyCode.BDT),
                Money.of("300.00", CurrencyCode.BDT),
                pStart, pEnd, pEnd, pEnd
        );
        assertThat(zeroRem.prorationFraction()).isEqualByComparingTo("0");
        assertThat(zeroRem.netAdjustment().amount()).isEqualByComparingTo("0.00");

        // HALF_EVEN tie test on exact 0.5 remaining fraction with odd cents:
        // 0.01 * 0.5 = 0.005 -> HALF_EVEN to 0.00; 0.03 * 0.5 = 0.015 -> HALF_EVEN to 0.02
        var tie = prorationCalculator.calculate(
                Money.of("0.01", CurrencyCode.USD),
                Money.of("0.03", CurrencyCode.USD),
                pStart, pEnd, pMid, pMid
        );
        assertThat(tie.unusedOldValue().amount()).isEqualByComparingTo("0.00");
        assertThat(tie.remainingNewValue().amount()).isEqualByComparingTo("0.02");
        assertThat(tie.netAdjustment().amount()).isEqualByComparingTo("0.02");

        // Currency mismatch throws CurrencyMismatchException
        assertThatThrownBy(() -> prorationCalculator.calculate(
                Money.of("100.00", CurrencyCode.USD),
                Money.of("100.00", CurrencyCode.BDT),
                pStart, pEnd, pMid, pMid
        )).isInstanceOf(CurrencyMismatchException.class);

        // Out-of-window effectiveAt throws INVALID_PRORATION_WINDOW
        assertThatThrownBy(() -> prorationCalculator.calculate(
                Money.of("100.00", CurrencyCode.USD),
                Money.of("200.00", CurrencyCode.USD),
                pStart, pEnd, pEnd.plusSeconds(1), pMid
        )).isInstanceOf(SubscriptionException.class)
                .satisfies(e -> assertThat(((SubscriptionException) e).getErrorCode())
                        .isEqualTo(SubscriptionErrorCode.INVALID_PRORATION_WINDOW));
    }

    private void assertInvalidTransition(SubscriptionStatus status, SubscriptionOperation op) {
        assertThatThrownBy(() -> stateMachine.validateTransition(status, op))
                .isInstanceOf(SubscriptionException.class)
                .satisfies(e -> assertThat(((SubscriptionException) e).getErrorCode())
                        .isEqualTo(SubscriptionErrorCode.INVALID_STATE_TRANSITION));
    }
}
