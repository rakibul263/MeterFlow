package com.meterflow.subscription.domain;

import com.meterflow.catalogue.api.BillingCycle;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Deterministic UTC calendar period boundary calculator supporting MONTHLY and ANNUAL cycles,
 * preserving billing anchors across short months and leap years (never fixed 30-day offsets).
 */
@Component
public class BillingPeriodCalculator {

    public SubscriptionPeriodWindow periodForIndex(
            BillingCycleAnchor anchor,
            BillingCycle billingCycle,
            int periodIndex
    ) {
        Objects.requireNonNull(anchor, "anchor is required");
        Objects.requireNonNull(billingCycle, "billingCycle is required");
        if (periodIndex < 0) {
            throw new IllegalArgumentException("periodIndex must be >= 0");
        }
        Instant start = boundaryAtStep(anchor, billingCycle, periodIndex);
        Instant end = boundaryAtStep(anchor, billingCycle, periodIndex + 1);
        return SubscriptionPeriodWindow.of(start, end);
    }

    /**
     * Computes the contiguous calendar billing period immediately following {@code completedPeriodEnd},
     * anchored on {@code anchor} regardless of prior trial or pause period offsets.
     */
    public SubscriptionPeriodWindow nextPeriodAfter(
            BillingCycleAnchor anchor,
            BillingCycle billingCycle,
            Instant completedPeriodEnd
    ) {
        Objects.requireNonNull(anchor, "anchor is required");
        Objects.requireNonNull(billingCycle, "billingCycle is required");
        Objects.requireNonNull(completedPeriodEnd, "completedPeriodEnd is required");

        YearMonth anchorMonth = YearMonth.from(ZonedDateTime.ofInstant(anchor.anchorTimestamp(), ZoneOffset.UTC));
        YearMonth endMonth = YearMonth.from(ZonedDateTime.ofInstant(completedPeriodEnd, ZoneOffset.UTC));
        long rawStep = switch (billingCycle) {
            case MONTHLY -> ChronoUnit.MONTHS.between(anchorMonth, endMonth);
            case ANNUAL -> ChronoUnit.YEARS.between(anchorMonth, endMonth);
        };
        int step = (int) Math.max(1L, rawStep);
        SubscriptionPeriodWindow candidate = periodForIndex(anchor, billingCycle, step);
        if (!candidate.periodStart().equals(completedPeriodEnd)) {
            BillingCycleAnchor fallback = BillingCycleAnchor.fromInstant(completedPeriodEnd);
            return periodForIndex(new BillingCycleAnchor(anchor.anchorDay(), fallback.anchorTimestamp()), billingCycle, 0);
        }
        return candidate;
    }

    public Instant computeTrialEnd(Instant trialStart, int trialDays) {
        Objects.requireNonNull(trialStart, "trialStart is required");
        if (trialDays <= 0) {
            throw new SubscriptionException(
                    SubscriptionErrorCode.INVALID_TRIAL_CONFIGURATION,
                    "trialDays must be > 0."
            );
        }
        ZonedDateTime utcStart = ZonedDateTime.ofInstant(trialStart, ZoneOffset.UTC);
        return utcStart.plusDays(trialDays).toInstant();
    }

    private Instant boundaryAtStep(BillingCycleAnchor anchor, BillingCycle cycle, int step) {
        ZonedDateTime base = ZonedDateTime.ofInstant(anchor.anchorTimestamp(), ZoneOffset.UTC);
        LocalTime localTime = base.toLocalTime();
        YearMonth baseMonth = YearMonth.from(base);

        YearMonth targetMonth = switch (cycle) {
            case MONTHLY -> baseMonth.plusMonths(step);
            case ANNUAL -> baseMonth.plusYears(step);
        };

        int clampedDay = Math.min(anchor.anchorDay(), targetMonth.lengthOfMonth());
        return targetMonth.atDay(clampedDay).atTime(localTime).atZone(ZoneOffset.UTC).toInstant();
    }
}
