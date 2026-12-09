package com.meterflow.catalogue.domain;

import com.meterflow.catalogue.api.ChargeCalculationOutcome;
import com.meterflow.shared.domain.Money;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Concrete Visitor assembling structured step-by-step calculation traces across a evaluated plan composite.
 */
public final class ChargeExplanationVisitor implements PricingBreakdownVisitor {

    private final List<PlanChargeComposite.ChargeCalculationOutcomeHolder> orderedLines = new ArrayList<>();
    private final List<Map<String, Object>> steps = new ArrayList<>();
    private Money subtotalBeforeCommitment;
    private BigDecimal minimumCommitmentAmount;
    private Money commitmentTopUpAmount;
    private BigDecimal preRoundingTotal;
    private Money finalTotal;

    @Override
    public void visitPlanComposite(PlanChargeComposite composite) {
        this.subtotalBeforeCommitment = composite.subtotalBeforeCommitment();
        this.preRoundingTotal = composite.preRoundingTotal();
        this.finalTotal = composite.finalTotal();
        this.commitmentTopUpAmount = Money.zero(composite.planVersion().currency());
    }

    @Override
    public void visitLeafCharge(LeafChargeNode leafNode) {
        ChargeCalculationOutcome outcome = leafNode.outcome();
        orderedLines.add(new PlanChargeComposite.ChargeCalculationOutcomeHolder(
                leafNode.component().sortOrder(), outcome));

        Map<String, Object> step = new LinkedHashMap<>();
        step.put("stepType", "CHARGE_COMPONENT");
        step.put("sortOrder", leafNode.component().sortOrder());
        step.put("componentId", outcome.componentId());
        step.put("componentName", outcome.componentName());
        step.put("chargeType", outcome.chargeType());
        step.put("originalQuantity", outcome.originalQuantity());
        step.put("freeAllowanceQuantity", outcome.freeAllowanceQuantity());
        step.put("consumedAllowanceQuantity", outcome.consumedAllowanceQuantity());
        step.put("billableQuantity", outcome.billableQuantity());
        step.put("preRoundingAmount", outcome.preRoundingAmount());
        step.put("finalAmount", outcome.finalAmount().amount());
        step.put("currency", outcome.finalAmount().currency().name());
        step.put("formulaSummary", outcome.formulaSummary());
        steps.add(step);
    }

    @Override
    public void visitMinimumCommitment(MinimumCommitmentNode commitmentNode) {
        this.minimumCommitmentAmount = commitmentNode.commitment().minimumAmount();
        this.commitmentTopUpAmount = commitmentNode.topUpAmount();
        this.finalTotal = commitmentNode.finalTotal();

        Map<String, Object> step = new LinkedHashMap<>();
        step.put("stepType", "PLAN_MINIMUM_COMMITMENT");
        step.put("subtotalBeforeCommitment", commitmentNode.subtotalBeforeCommitment().amount());
        step.put("minimumCommitmentAmount", commitmentNode.commitment().minimumAmount());
        step.put("commitmentTopUpAmount", commitmentNode.topUpAmount().amount());
        step.put("finalTotal", commitmentNode.finalTotal().amount());
        step.put("currency", commitmentNode.finalTotal().currency().name());
        steps.add(step);
    }

    public Map<String, Object> buildTraceSummary(PricingPlanVersionModel version) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("pricingPlanId", version.pricingPlanId());
        summary.put("pricingPlanVersionId", version.id());
        summary.put("planCode", version.planCode());
        summary.put("versionNumber", version.versionNumber());
        summary.put("currency", version.currency().name());
        summary.put("roundingMode", Money.ROUNDING_MODE.name());
        summary.put("subtotalBeforeCommitment", subtotalBeforeCommitment.amount());
        summary.put("minimumCommitmentAmount", minimumCommitmentAmount);
        summary.put("commitmentTopUpAmount", commitmentTopUpAmount.amount());
        summary.put("preRoundingTotal", preRoundingTotal);
        summary.put("finalTotalAmount", finalTotal.amount());
        summary.put("steps", List.copyOf(steps));
        return Collections.unmodifiableMap(summary);
    }

    public List<PlanChargeComposite.ChargeCalculationOutcomeHolder> orderedLines() {
        return List.copyOf(orderedLines);
    }
}
