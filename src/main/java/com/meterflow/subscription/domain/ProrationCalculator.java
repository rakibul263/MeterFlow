package com.meterflow.subscription.domain;

import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.CurrencyMismatchException;
import com.meterflow.shared.domain.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Pure financial domain calculator computing deterministic mid-cycle proration adjustments
 * using exact UTC timestamp ratios at MathContext.DECIMAL128 with single-point HALF_EVEN scale-2 rounding.
 */
@Component
public class ProrationCalculator {

    private static final BigDecimal NANOS_PER_SECOND = BigDecimal.valueOf(1_000_000_000L);
    private static final int PERSISTED_FRACTION_SCALE = 12;

    public Money extractRecurringAmount(PricingPlanVersionResponse planVersion, int seatCount) {
        Objects.requireNonNull(planVersion, "planVersion is required");
        if (seatCount < 1) {
            throw new SubscriptionException(
                    SubscriptionErrorCode.INVALID_SUBSCRIPTION_CHANGE,
                    "seatCount must be >= 1."
            );
        }
        CurrencyCode currency = planVersion.currency();
        BigDecimal total = BigDecimal.ZERO;

        for (PricingComponentResponse component : planVersion.components()) {
            if (!component.proratable()) {
                continue;
            }
            String type = component.chargeType();
            if (BuiltInChargeTypes.FLAT_FEE.equals(type)
                    && component.configuration() != null
                    && component.configuration().flatAmount() != null) {
                total = total.add(component.configuration().flatAmount(), Money.INTERMEDIATE_CONTEXT);
            } else if (BuiltInChargeTypes.PER_SEAT.equals(type)
                    && component.configuration() != null
                    && component.configuration().seatPrice() != null) {
                BigDecimal seatLine = component.configuration().seatPrice()
                        .multiply(BigDecimal.valueOf(seatCount), Money.INTERMEDIATE_CONTEXT);
                total = total.add(seatLine, Money.INTERMEDIATE_CONTEXT);
            }
        }
        return Money.ofNonNegative(total, currency);
    }

    public ProrationResult calculate(
            Money oldRecurringAmount,
            Money newRecurringAmount,
            Instant periodStart,
            Instant periodEnd,
            Instant effectiveAt,
            Instant calculatedAt
    ) {
        Objects.requireNonNull(oldRecurringAmount, "oldRecurringAmount is required");
        Objects.requireNonNull(newRecurringAmount, "newRecurringAmount is required");
        Objects.requireNonNull(periodStart, "periodStart is required");
        Objects.requireNonNull(periodEnd, "periodEnd is required");
        Objects.requireNonNull(effectiveAt, "effectiveAt is required");
        Objects.requireNonNull(calculatedAt, "calculatedAt is required");

        oldRecurringAmount.validateCurrencyCompatibility(newRecurringAmount);
        CurrencyCode currency = oldRecurringAmount.currency();

        if (!periodEnd.isAfter(periodStart)) {
            throw new SubscriptionException(
                    SubscriptionErrorCode.INVALID_PRORATION_WINDOW,
                    "periodEnd must be strictly after periodStart."
            );
        }
        if (effectiveAt.isBefore(periodStart) || effectiveAt.isAfter(periodEnd)) {
            throw new SubscriptionException(
                    SubscriptionErrorCode.INVALID_PRORATION_WINDOW,
                    "effectiveAt (" + effectiveAt + ") must lie within [" + periodStart + ", " + periodEnd + "]."
            );
        }

        Duration totalDuration = Duration.between(periodStart, periodEnd);
        Duration remainingDuration = Duration.between(effectiveAt, periodEnd);

        BigDecimal totalNanos = toNanosBigDecimal(totalDuration);
        BigDecimal remainingNanos = toNanosBigDecimal(remainingDuration);
        if (totalNanos.compareTo(BigDecimal.ZERO) <= 0) {
            throw new SubscriptionException(
                    SubscriptionErrorCode.INVALID_PRORATION_WINDOW,
                    "Total period duration must be positive."
            );
        }

        BigDecimal rawFraction = remainingNanos.compareTo(BigDecimal.ZERO) == 0
                ? BigDecimal.ZERO
                : remainingNanos.divide(totalNanos, Money.INTERMEDIATE_CONTEXT);

        BigDecimal rawUnusedOld = oldRecurringAmount.amount().multiply(rawFraction, Money.INTERMEDIATE_CONTEXT);
        BigDecimal rawRemainingNew = newRecurringAmount.amount().multiply(rawFraction, Money.INTERMEDIATE_CONTEXT);

        Money unusedOldValue = Money.ofNonNegative(rawUnusedOld, currency);
        Money remainingNewValue = Money.ofNonNegative(rawRemainingNew, currency);
        Money netAdjustment = remainingNewValue.subtract(unusedOldValue);

        BigDecimal persistedFraction = rawFraction.setScale(PERSISTED_FRACTION_SCALE, RoundingMode.HALF_EVEN);

        Map<String, Object> trace = new LinkedHashMap<>();
        trace.put("currency", currency.name());
        trace.put("oldRecurringAmount", oldRecurringAmount.amount());
        trace.put("newRecurringAmount", newRecurringAmount.amount());
        trace.put("periodStart", periodStart.toString());
        trace.put("periodEnd", periodEnd.toString());
        trace.put("effectiveAt", effectiveAt.toString());
        trace.put("totalDurationSeconds", totalDuration.getSeconds());
        trace.put("remainingDurationSeconds", remainingDuration.getSeconds());
        trace.put("rawProrationFraction", rawFraction.toPlainString());
        trace.put("persistedFraction", persistedFraction);
        trace.put("rawUnusedOldValue", rawUnusedOld);
        trace.put("rawRemainingNewValue", rawRemainingNew);
        trace.put("unusedOldValue", unusedOldValue.amount());
        trace.put("remainingNewValue", remainingNewValue.amount());
        trace.put("netAdjustmentAmount", netAdjustment.amount());
        trace.put("roundingMode", Money.ROUNDING_MODE.name());
        trace.put("calculatedAt", calculatedAt.toString());

        return new ProrationResult(
                oldRecurringAmount,
                newRecurringAmount,
                periodStart,
                periodEnd,
                effectiveAt,
                remainingDuration.getSeconds(),
                totalDuration.getSeconds(),
                persistedFraction,
                unusedOldValue,
                remainingNewValue,
                netAdjustment,
                Money.ROUNDING_MODE.name(),
                calculatedAt,
                Map.copyOf(trace)
        );
    }

    private BigDecimal toNanosBigDecimal(Duration duration) {
        return BigDecimal.valueOf(duration.getSeconds())
                .multiply(NANOS_PER_SECOND, MathContext.DECIMAL128)
                .add(BigDecimal.valueOf(duration.getNano()), MathContext.DECIMAL128);
    }

    public record ProrationResult(
            Money oldRecurringAmount,
            Money newRecurringAmount,
            Instant periodStart,
            Instant periodEnd,
            Instant effectiveAt,
            long remainingDurationSeconds,
            long totalDurationSeconds,
            BigDecimal prorationFraction,
            Money unusedOldValue,
            Money remainingNewValue,
            Money netAdjustment,
            String roundingMode,
            Instant calculatedAt,
            Map<String, Object> tracePayload
    ) {
    }
}
