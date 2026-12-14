package com.meterflow.qa1;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Phase 13 QA1 INDEPENDENT reference calculator.
 *
 * Implements the documented MeterFlow financial specification (ADR-004 and
 * docs/implementation/money-and-rounding.md) completely from scratch, with no
 * dependency on any MeterFlow production class:
 *
 *  - Intermediate arithmetic at DECIMAL128, never double/float.
 *  - Single-point HALF_EVEN rounding to currency scale 2 at each component line.
 *  - Free allowance deducted once before the charge formula.
 *  - GRADUATED tiering: each tier slice charged at its own unit price, sums exact.
 *  - VOLUME tiering: whole quantity at the single tier matching the total.
 *  - PACKAGE (CEILING): ceil(billable / packageSize) * packagePrice.
 *  - PER_SEAT: seats * seatPrice.
 *  - Plan-level minimum commitment: top-up to the minimum, added after subtotal.
 *  - EXCLUSIVE tax: round2(basis * rate / 100) once over the whole taxable basis.
 *
 * Rounding rule: a component amount is computed unrounded at DECIMAL128 and then
 * rounded exactly once with HALF_EVEN to scale 2; already-rounded component
 * amounts are summed exactly; tax is rounded once to scale 2.
 */
public final class Qa1ReferenceCalculator {

    private static final MathContext MC = MathContext.DECIMAL128;
    private static final int SCALE = 2;
    private static final RoundingMode ROUND = RoundingMode.HALF_EVEN;

    /** Per-customer expected invoice, all amounts already rounded to scale 2. */
    public record ExpectedInvoice(
            int customerIndex,
            String currency,
            Map<String, BigDecimal> componentAmounts, // component display name -> final amount
            BigDecimal subtotal,
            BigDecimal commitmentTopUp,
            BigDecimal tax,
            BigDecimal grandTotal
    ) {
    }

    /** Accepted usage sums for one customer for the billed period. */
    public record UsageSums(BigDecimal apiCalls, BigDecimal storageMb) {
    }

    /**
     * Computes the expected invoice for a customer on the MIXED_BDT plan
     * (BDT, 3 seats, plan minimum commitment 1000.00).
     */
    public static ExpectedInvoice computeMixedBdt(int customerIndex, UsageSums sums) {
        BigDecimal flat = new BigDecimal(Qa1PricingSpec.PLAN_A_FLAT_AMOUNT);
        BigDecimal allowance = new BigDecimal(Qa1PricingSpec.PLAN_A_API_ALLOWANCE);
        BigDecimal unitPrice = new BigDecimal(Qa1PricingSpec.PLAN_A_UNIT_PRICE);
        BigDecimal pkgSize = new BigDecimal(Qa1PricingSpec.PLAN_A_PACKAGE_SIZE);
        BigDecimal pkgPrice = new BigDecimal(Qa1PricingSpec.PLAN_A_PACKAGE_PRICE);
        BigDecimal seatPrice = new BigDecimal(Qa1PricingSpec.PLAN_A_SEAT_PRICE);
        BigDecimal minimum = new BigDecimal(Qa1PricingSpec.PLAN_A_MIN_COMMITMENT);

        // PER_UNIT with 1000 free units
        BigDecimal apiBillable = sums.apiCalls().subtract(allowance, MC);
        if (apiBillable.signum() < 0) {
            apiBillable = BigDecimal.ZERO;
        }
        BigDecimal perUnit = apiBillable.multiply(unitPrice, MC).setScale(SCALE, ROUND);

        // PACKAGE (CEILING) on the full API usage (no allowance on this component)
        BigDecimal packages = sums.apiCalls().signum() == 0
                ? BigDecimal.ZERO
                : sums.apiCalls().divide(pkgSize, 0, RoundingMode.CEILING);
        BigDecimal pkg = packages.multiply(pkgPrice, MC).setScale(SCALE, ROUND);

        // GRADUATED tiers on storage
        BigDecimal graduated = BigDecimal.ZERO;
        BigDecimal remaining = sums.storageMb();
        for (Qa1PricingSpec.Tier tier : Qa1PricingSpec.PLAN_A_STORAGE_TIERS) {
            BigDecimal lower = tier.lower();
            BigDecimal upper = tier.upper();
            BigDecimal slice;
            if (upper == null) {
                // unbounded last tier: everything left above the lower bound
                slice = remaining.max(BigDecimal.ZERO);
            } else {
                BigDecimal tierWidth = upper.subtract(lower, MC);
                slice = remaining.min(tierWidth).max(BigDecimal.ZERO);
            }
            if (slice.signum() <= 0) {
                continue;
            }
            graduated = graduated.add(slice.multiply(tier.price(), MC), MC);
            remaining = remaining.subtract(slice, MC);
            if (upper == null) {
                break;
            }
        }
        graduated = graduated.setScale(SCALE, ROUND);

        BigDecimal seats = BigDecimal.valueOf(Qa1PricingSpec.PLAN_A_SEATS)
                .multiply(seatPrice, MC).setScale(SCALE, ROUND);
        BigDecimal flatRounded = flat.setScale(SCALE, ROUND);

        Map<String, BigDecimal> components = new HashMap<>();
        components.put("Platform Fee", flatRounded);
        components.put("API Usage", perUnit);
        components.put("API Package Blocks", pkg);
        components.put("Graduated Storage", graduated);
        components.put("Seats", seats);

        BigDecimal subtotal = flatRounded.add(perUnit).add(pkg).add(graduated).add(seats);
        BigDecimal topUp = minimum.compareTo(subtotal) > 0
                ? minimum.subtract(subtotal).setScale(SCALE, ROUND)
                : BigDecimal.ZERO.setScale(SCALE, ROUND);
        BigDecimal total = subtotal.add(topUp);

        BigDecimal tax = total.multiply(new BigDecimal(Qa1PricingSpec.TAX_RATE_PERCENT))
                .divide(BigDecimal.valueOf(100), MC)
                .setScale(SCALE, ROUND);
        return new ExpectedInvoice(customerIndex, "BDT", components, subtotal, topUp, tax,
                total.add(tax));
    }

    /**
     * Computes the expected invoice for a customer on the TIERED_USD plan
     * (USD, 1 seat, no commitment).
     */
    public static ExpectedInvoice computeTieredUsd(int customerIndex, UsageSums sums) {
        BigDecimal flat = new BigDecimal(Qa1PricingSpec.PLAN_B_FLAT_AMOUNT).setScale(SCALE, ROUND);

        Qa1PricingSpec.Tier matched = null;
        for (Qa1PricingSpec.Tier tier : Qa1PricingSpec.PLAN_B_VOLUME_TIERS) {
            if (tier.upper() == null || sums.apiCalls().compareTo(tier.upper()) < 0) {
                matched = tier;
                break;
            }
        }
        BigDecimal volume = sums.apiCalls().multiply(matched.price(), MC).setScale(SCALE, ROUND);

        Map<String, BigDecimal> components = new HashMap<>();
        components.put("USD Platform Fee", flat);
        components.put("Volume Tiered API", volume);

        BigDecimal subtotal = flat.add(volume);
        BigDecimal tax = subtotal.multiply(new BigDecimal(Qa1PricingSpec.TAX_RATE_PERCENT))
                .divide(BigDecimal.valueOf(100), MC)
                .setScale(SCALE, ROUND);
        return new ExpectedInvoice(customerIndex, "USD", components, subtotal,
                BigDecimal.ZERO.setScale(SCALE, ROUND), tax, subtotal.add(tax));
    }

    /** Returns the expected customer id (stable across runs given the run id). */
    public static UUID customerId(int index, UUID runId) {
        return UUID.nameUUIDFromBytes((runId + ":qa1-customer:" + index).getBytes());
    }
}
