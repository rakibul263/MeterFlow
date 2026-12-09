package com.meterflow.simulation.domain;

import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.PricingCalculationLineResponse;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.catalogue.api.TierSpec;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.stream.Collectors;

/**
 * Pure explainability formatter translating pricing components and tier/allowance/package/commitment
 * structures into clear administrator-facing descriptions of cost variances.
 */
@Component
public class PricingRuleExplainer {

    public String describeComponentRule(PricingComponentResponse comp) {
        if (comp == null) {
            return "Not configured in plan version";
        }
        StringBuilder sb = new StringBuilder();
        String type = comp.chargeType();
        sb.append(type);
        if (comp.configuration() != null) {
            var cfg = comp.configuration();
            if (BuiltInChargeTypes.FLAT_FEE.equalsIgnoreCase(type) && cfg.flatAmount() != null) {
                sb.append(" flat ").append(cfg.flatAmount().toPlainString());
            } else if (BuiltInChargeTypes.PER_UNIT.equalsIgnoreCase(type) && cfg.unitPrice() != null) {
                sb.append(" @ ").append(cfg.unitPrice().toPlainString()).append("/unit");
            } else if (BuiltInChargeTypes.PACKAGE.equalsIgnoreCase(type)
                    && cfg.packageSize() != null && cfg.packagePrice() != null) {
                sb.append(" ").append(cfg.packagePrice().toPlainString())
                        .append(" per ").append(cfg.packageSize().toPlainString())
                        .append(" (").append(cfg.packageRoundingPolicy()).append(")");
            } else if (BuiltInChargeTypes.PER_SEAT.equalsIgnoreCase(type) && cfg.seatPrice() != null) {
                sb.append(" @ ").append(cfg.seatPrice().toPlainString()).append("/seat");
            }
        }
        if (comp.tiers() != null && !comp.tiers().isEmpty()) {
            String tierSummary = comp.tiers().stream()
                    .sorted(Comparator.comparingInt(TierSpec::tierIndex))
                    .map(t -> "[" + t.lowerBound().toPlainString() + ".."
                            + (t.upperBound() != null ? t.upperBound().toPlainString() : "∞")
                            + ")=" + (t.unitPrice() != null ? t.unitPrice().toPlainString() : "0"))
                    .collect(Collectors.joining(", "));
            sb.append(" tiers: ").append(tierSummary);
        }
        if (comp.freeAllowance() != null && comp.freeAllowance().allowanceQuantity() != null) {
            sb.append(" (free allowance: ")
                    .append(comp.freeAllowance().allowanceQuantity().toPlainString())
                    .append(")");
        }
        if (comp.minimumCommitment() != null && comp.minimumCommitment().minimumAmount() != null) {
            sb.append(" (min commit: ")
                    .append(comp.minimumCommitment().minimumAmount().toPlainString())
                    .append(")");
        }
        return sb.toString();
    }

    public String describeLineRule(PricingCalculationLineResponse line) {
        if (line == null) {
            return "No matching calculation line";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(line.chargeType());
        if (line.unitPrice() != null) {
            sb.append(" @ ").append(line.unitPrice().toPlainString());
        }
        if (line.packageSize() != null) {
            sb.append(" pkg ").append(line.packageSize().toPlainString());
        }
        if (line.freeAllowanceQuantity() != null && line.freeAllowanceQuantity().compareTo(BigDecimal.ZERO) > 0) {
            sb.append(" (allowance ").append(line.freeAllowanceQuantity().toPlainString()).append(")");
        }
        if (line.tierAllocations() != null && !line.tierAllocations().isEmpty()) {
            sb.append(" across ").append(line.tierAllocations().size()).append(" tier(s)");
        }
        if (line.commitmentTopUpAmount() != null && line.commitmentTopUpAmount().compareTo(BigDecimal.ZERO) > 0) {
            sb.append(" +minCommit top-up ").append(line.commitmentTopUpAmount().toPlainString());
        }
        return sb.toString();
    }

    public String explainDifference(
            String metricOrBucketLabel,
            PricingComponentResponse origComp,
            PricingComponentResponse altComp,
            PricingCalculationLineResponse origLine,
            PricingCalculationLineResponse altLine,
            BigDecimal origAmount,
            BigDecimal altAmount,
            boolean revisionDrift
    ) {
        int cmp = altAmount.compareTo(origAmount);
        if (origComp == null && origLine == null && altComp != null) {
            return metricOrBucketLabel + " introduced in alternative plan version (" + describeComponentRule(altComp) + ").";
        }
        if (altComp == null && altLine == null && (origComp != null || origLine != null)) {
            return metricOrBucketLabel + " removed/unpriced in alternative plan version.";
        }
        StringBuilder reason = new StringBuilder();
        if (origComp != null && altComp != null && !origComp.chargeType().equalsIgnoreCase(altComp.chargeType())) {
            reason.append("Charge model changed from ")
                    .append(origComp.chargeType()).append(" to ").append(altComp.chargeType()).append(". ");
        } else if (cmp > 0) {
            reason.append("Alternative plan increased charge by ")
                    .append(altAmount.subtract(origAmount).toPlainString()).append(". ");
        } else if (cmp < 0) {
            reason.append("Alternative plan reduced charge by ")
                    .append(origAmount.subtract(altAmount).toPlainString()).append(". ");
        } else {
            reason.append("Identical calculated charge across both versions. ");
        }
        if (origLine != null && altLine != null) {
            BigDecimal origAllow = origLine.freeAllowanceQuantity() != null ? origLine.freeAllowanceQuantity() : BigDecimal.ZERO;
            BigDecimal altAllow = altLine.freeAllowanceQuantity() != null ? altLine.freeAllowanceQuantity() : BigDecimal.ZERO;
            if (origAllow.compareTo(altAllow) != 0) {
                reason.append("Free allowance shifted from ")
                        .append(origAllow.toPlainString()).append(" to ").append(altAllow.toPlainString()).append(". ");
            }
        }
        if (revisionDrift) {
            reason.append("Note: Phase 4 aggregation revision advanced after original invoice creation.");
        }
        return reason.toString().trim();
    }

    public String describePlanSummary(PricingPlanVersionResponse plan) {
        if (plan == null) return "Unknown plan version";
        String minCommit = plan.planMinimumCommitment() != null
                ? " + min commitment " + plan.planMinimumCommitment().minimumAmount().toPlainString()
                : "";
        return plan.planCode() + " v" + plan.versionNumber() + " (" + plan.currency().name() + minCommit + ")";
    }
}
