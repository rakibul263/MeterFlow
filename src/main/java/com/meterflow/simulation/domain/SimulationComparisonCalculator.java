package com.meterflow.simulation.domain;

import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.PricingCalculationLineResponse;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.invoicing.api.InvoiceLineResponse;
import com.meterflow.invoicing.api.InvoiceLineType;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;

/**
 * Pure monetary comparison calculator computing pre-tax/tax-comparable totals, absolute delta,
 * and percentage delta with zero floating-point arithmetic and safe zero-denominator handling.
 */
@Component
public class SimulationComparisonCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public BucketBreakdown summarizeFromTrace(
            PricingCalculationTraceResponse trace,
            CurrencyCode currency
    ) {
        if (trace == null) {
            Money zero = Money.zero(currency);
            return new BucketBreakdown(zero, zero, zero);
        }
        Money usage = Money.zero(currency);
        Money recurring = Money.zero(currency);
        for (PricingCalculationLineResponse line : trace.lines()) {
            Money amt = Money.ofNonNegative(line.finalAmount(), currency);
            if (isRecurringLine(line.chargeType(), line.metricId())) {
                recurring = recurring.add(amt);
            } else {
                usage = usage.add(amt);
            }
        }
        Money total = Money.ofNonNegative(trace.finalTotalAmount(), currency);
        return new BucketBreakdown(usage, recurring, total);
    }

    public BucketBreakdown summarizeFromInvoiceLines(
            List<InvoiceLineResponse> lines,
            CurrencyCode currency
    ) {
        Money usage = Money.zero(currency);
        Money recurring = Money.zero(currency);
        Money prorationExcluded = Money.zero(currency);

        if (lines != null) {
            for (InvoiceLineResponse line : lines) {
                Money gross = Money.of(line.grossAmount(), currency);
                if (line.lineType() == InvoiceLineType.PRORATION_ADJUSTMENT) {
                    prorationExcluded = prorationExcluded.add(gross);
                } else if (line.lineType() == InvoiceLineType.RECURRING_FEE) {
                    recurring = recurring.add(gross);
                } else if (line.lineType() == InvoiceLineType.USAGE_CHARGE
                        || line.lineType() == InvoiceLineType.OTHER_CONFIGURED_CHARGE) {
                    usage = usage.add(gross);
                }
            }
        }
        Money comparableSubtotal = usage.add(recurring);
        return new BucketBreakdown(usage, recurring, comparableSubtotal, prorationExcluded);
    }

    public ComparisonDelta computeDelta(
            Money originalComparable,
            Money simulatedComparable
    ) {
        originalComparable.validateCurrencyCompatibility(simulatedComparable);
        Money diff = simulatedComparable.subtract(originalComparable);
        BigDecimal pct = computePercentageDelta(originalComparable.amount(), diff.amount());
        return new ComparisonDelta(diff, pct);
    }

    public BigDecimal computePercentageDelta(BigDecimal baselineAmount, BigDecimal deltaAmount) {
        if (baselineAmount == null || deltaAmount == null) {
            return null;
        }
        if (baselineAmount.compareTo(BigDecimal.ZERO) == 0) {
            return deltaAmount.compareTo(BigDecimal.ZERO) == 0
                    ? BigDecimal.ZERO.setScale(4, RoundingMode.HALF_EVEN)
                    : null;
        }
        return deltaAmount
                .multiply(HUNDRED, MathContext.DECIMAL128)
                .divide(baselineAmount, 4, RoundingMode.HALF_EVEN);
    }

    public boolean isRecurringLine(String chargeType, java.util.UUID metricId) {
        return BuiltInChargeTypes.FLAT_FEE.equalsIgnoreCase(chargeType) || metricId == null;
    }

    public record BucketBreakdown(
            Money usageAmount,
            Money recurringAmount,
            Money subtotalAmount,
            Money excludedProrationAmount
    ) {
        public BucketBreakdown(Money usageAmount, Money recurringAmount, Money subtotalAmount) {
            this(usageAmount, recurringAmount, subtotalAmount, Money.zero(subtotalAmount.currency()));
        }
    }

    public record ComparisonDelta(Money differenceAmount, BigDecimal differencePercentage) {
    }
}
