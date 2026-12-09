package com.meterflow.catalogue.domain;

import com.meterflow.catalogue.api.ChargeCalculationContext;
import com.meterflow.catalogue.api.ChargeCalculationOutcome;
import com.meterflow.catalogue.api.ChargeCalculator;
import com.meterflow.catalogue.api.FreeAllowanceSpec;
import com.meterflow.catalogue.api.MinimumCommitmentSpec;
import com.meterflow.catalogue.api.PackageRoundingPolicy;
import com.meterflow.catalogue.api.PricingPeriod;
import com.meterflow.catalogue.api.ResolvedUsageInput;
import com.meterflow.catalogue.api.TierAllocationTrace;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.domain.CurrencyMismatchException;
import com.meterflow.shared.domain.Money;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Template Method base enforcing currency compatibility, free allowance deduction once,
 * DECIMAL128 unrounded calculation intermediates, single-point HALF_EVEN rounding,
 * and optional component-level minimum commitment enforcement.
 */
public abstract class AbstractChargeCalculator implements ChargeCalculator {

    @Override
    public final ChargeCalculationOutcome calculate(ChargeCalculationContext context) {
        Objects.requireNonNull(context, "charge calculation context is required");
        validateConfiguration(context.configuration(), context.tiers());

        if (context.configuration().currency() != context.currency()) {
            throw new CurrencyMismatchException(context.currency(), context.configuration().currency());
        }

        ResolvedUsageInput usage = context.usageInput();
        BigDecimal rawQuantity = resolveAndValidateQuantity(context, usage);

        AllowanceResult allowanceResult = deductFreeAllowanceOnce(
                rawQuantity, context.freeAllowance(), context.pricingPeriod());

        RawChargeComputation computed = computeRawCharge(context, allowanceResult.billableQuantity());
        if (computed.preRoundingAmount() == null || computed.preRoundingAmount().compareTo(BigDecimal.ZERO) < 0) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "Computed charge amount cannot be negative."
            );
        }

        Money roundedLineAmount = Money.ofNonNegative(computed.preRoundingAmount(), context.currency());
        BigDecimal minimumAmount = null;
        BigDecimal topUpAmount = BigDecimal.ZERO;
        Money finalLineAmount = roundedLineAmount;

        MinimumCommitmentSpec commitment = context.componentMinimumCommitment();
        if (commitment != null) {
            if (commitment.currency() != context.currency()) {
                throw new CurrencyMismatchException(context.currency(), commitment.currency());
            }
            Money minimumMoney = Money.ofNonNegative(commitment.minimumAmount(), context.currency());
            minimumAmount = minimumMoney.amount();
            if (roundedLineAmount.compareTo(minimumMoney) < 0) {
                topUpAmount = minimumMoney.subtract(roundedLineAmount).amount();
                finalLineAmount = minimumMoney;
            }
        }

        return ChargeCalculationOutcome.builder()
                .componentId(context.componentId())
                .componentName(context.componentName())
                .chargeType(supportedChargeType())
                .metricId(usage != null ? usage.metricId() : null)
                .metricCode(usage != null ? usage.metricCode() : null)
                .aggregationId(usage != null ? usage.aggregationId() : null)
                .aggregationRevision(usage != null ? usage.aggregationRevision() : null)
                .originalQuantity(rawQuantity)
                .freeAllowanceQuantity(allowanceResult.configuredAllowance())
                .consumedAllowanceQuantity(allowanceResult.consumedAllowance())
                .billableQuantity(allowanceResult.billableQuantity())
                .appliedUnitPrice(computed.appliedUnitPrice())
                .packageSize(computed.packageSize())
                .packageRoundingPolicy(computed.packageRoundingPolicy())
                .packagesCharged(computed.packagesCharged())
                .tierAllocations(computed.tierAllocations())
                .minimumCommitmentAmount(minimumAmount)
                .commitmentTopUpAmount(topUpAmount)
                .preRoundingAmount(computed.preRoundingAmount())
                .finalAmount(finalLineAmount)
                .roundingMode(Money.ROUNDING_MODE.name())
                .formulaSummary(computed.formulaSummary())
                .extraDetails(computed.extraDetails())
                .build();
    }

    protected boolean requiresUsageInput() {
        return true;
    }

    protected abstract RawChargeComputation computeRawCharge(
            ChargeCalculationContext context,
            BigDecimal billableQuantity
    );

    private BigDecimal resolveAndValidateQuantity(ChargeCalculationContext context, ResolvedUsageInput usage) {
        if (!requiresUsageInput()) {
            if (usage != null && usage.quantity() != null && usage.quantity().compareTo(BigDecimal.ZERO) < 0) {
                throw new CatalogueException(
                        CatalogueErrorCode.QUANTITY_INVALID,
                        "Usage quantity cannot be negative for component '" + context.componentName() + "'."
                );
            }
            return usage != null && usage.quantity() != null ? usage.quantity() : BigDecimal.ZERO;
        }
        if (usage == null || usage.quantity() == null) {
            throw new CatalogueException(
                    CatalogueErrorCode.USAGE_AGGREGATION_NOT_FOUND,
                    "Missing aggregated usage input for component '" + context.componentName() + "'."
            );
        }
        BigDecimal qty = usage.quantity();
        if (qty.compareTo(BigDecimal.ZERO) < 0) {
            throw new CatalogueException(
                    CatalogueErrorCode.QUANTITY_INVALID,
                    "Negative quantity '" + qty + "' is not permitted for pricing component '" + context.componentName() + "'."
            );
        }
        return qty;
    }

    private AllowanceResult deductFreeAllowanceOnce(
            BigDecimal rawQuantity,
            FreeAllowanceSpec freeAllowance,
            PricingPeriod period
    ) {
        if (freeAllowance == null) {
            return new AllowanceResult(BigDecimal.ZERO, BigDecimal.ZERO, rawQuantity);
        }
        if (freeAllowance.allowanceQuantity() == null
                || freeAllowance.allowanceQuantity().compareTo(BigDecimal.ZERO) < 0) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "Free allowance quantity must be non-negative."
            );
        }
        if (freeAllowance.windowGranularity() == null) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "Free allowance reset window granularity must be specified explicitly."
            );
        }
        if (period.granularity() != WindowGranularity.CUSTOM
                && freeAllowance.windowGranularity() != period.granularity()) {
            throw new CatalogueException(
                    CatalogueErrorCode.AGGREGATION_CONTRACT_MISMATCH,
                    "Free allowance window granularity " + freeAllowance.windowGranularity()
                            + " does not match calculation window granularity " + period.granularity() + "."
            );
        }
        BigDecimal allowance = freeAllowance.allowanceQuantity();
        BigDecimal consumed = rawQuantity.min(allowance).max(BigDecimal.ZERO);
        BigDecimal billable = rawQuantity.subtract(consumed).max(BigDecimal.ZERO);
        return new AllowanceResult(allowance, consumed, billable);
    }

    private record AllowanceResult(
            BigDecimal configuredAllowance,
            BigDecimal consumedAllowance,
            BigDecimal billableQuantity
    ) {
    }

    protected record RawChargeComputation(
            BigDecimal preRoundingAmount,
            BigDecimal appliedUnitPrice,
            BigDecimal packageSize,
            PackageRoundingPolicy packageRoundingPolicy,
            BigDecimal packagesCharged,
            List<TierAllocationTrace> tierAllocations,
            String formulaSummary,
            Map<String, Object> extraDetails
    ) {
    }
}
