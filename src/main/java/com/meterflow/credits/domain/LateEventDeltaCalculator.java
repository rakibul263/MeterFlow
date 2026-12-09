package com.meterflow.credits.domain;

import com.meterflow.credits.api.LateEventAdjustmentDirection;
import com.meterflow.invoicing.api.InvoiceLineType;
import com.meterflow.invoicing.api.InvoiceTaxLineResponse;
import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Pure financial delta calculator for late-arriving usage events (within 72h grace)
 * evaluated under the historical finalized invoice's pricing version and tax snapshots.
 */
@Component
public class LateEventDeltaCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public LateDeltaResult computeDelta(
            CurrencyCode currency,
            Money originalUsageAndCommitmentSubtotal,
            Money recalculatedUsageAndCommitmentSubtotal,
            List<InvoiceTaxLineResponse> originalTaxSnapshots
    ) {
        Objects.requireNonNull(currency, "currency is required");
        Objects.requireNonNull(originalUsageAndCommitmentSubtotal, "original subtotal is required");
        Objects.requireNonNull(recalculatedUsageAndCommitmentSubtotal, "recalculated subtotal is required");
        originalUsageAndCommitmentSubtotal.validateCurrencyCompatibility(currency);
        recalculatedUsageAndCommitmentSubtotal.validateCurrencyCompatibility(currency);

        Money netSubtotalDelta = recalculatedUsageAndCommitmentSubtotal.subtract(originalUsageAndCommitmentSubtotal);
        if (netSubtotalDelta.isZero()) {
            Money zero = Money.zero(currency);
            return new LateDeltaResult(zero, zero, zero, LateEventAdjustmentDirection.ZERO);
        }

        BigDecimal sign = netSubtotalDelta.isNegative() ? BigDecimal.valueOf(-1) : BigDecimal.ONE;
        Money absSubtotal = Money.of(netSubtotalDelta.amount().abs(), currency);

        BigDecimal rawAbsTax = BigDecimal.ZERO;
        if (originalTaxSnapshots != null) {
            for (InvoiceTaxLineResponse snap : originalTaxSnapshots) {
                if (snap.taxAmount().compareTo(BigDecimal.ZERO) > 0
                        && snap.applicableCategory().matches(InvoiceLineType.USAGE_CHARGE)
                        && snap.calculationMode() == TaxCalculationMode.EXCLUSIVE) {
                    BigDecimal piece = absSubtotal.amount()
                            .multiply(snap.ratePercent(), Money.INTERMEDIATE_CONTEXT)
                            .divide(HUNDRED, Money.INTERMEDIATE_CONTEXT);
                    rawAbsTax = rawAbsTax.add(piece, Money.INTERMEDIATE_CONTEXT);
                }
            }
        }

        Money absTaxDelta = Money.ofNonNegative(rawAbsTax, currency);
        Money taxDelta = Money.of(absTaxDelta.amount().multiply(sign, Money.INTERMEDIATE_CONTEXT), currency);
        Money netTotalDelta = netSubtotalDelta.add(taxDelta);

        LateEventAdjustmentDirection direction = netTotalDelta.isZero()
                ? LateEventAdjustmentDirection.ZERO
                : (netTotalDelta.isNegative() ? LateEventAdjustmentDirection.CREDIT : LateEventAdjustmentDirection.DEBIT);

        return new LateDeltaResult(netSubtotalDelta, taxDelta, netTotalDelta, direction);
    }

    public record LateDeltaResult(
            Money netSubtotalDelta,
            Money taxDelta,
            Money netTotalDelta,
            LateEventAdjustmentDirection direction
    ) {
    }
}
