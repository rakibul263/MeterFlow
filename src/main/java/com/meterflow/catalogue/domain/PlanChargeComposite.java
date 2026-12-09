package com.meterflow.catalogue.domain;

import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Composite aggregating ordered {@link LeafChargeNode} components and optional plan-level minimum commitment.
 */
public final class PlanChargeComposite implements PricingTreeNode {

    private final PricingPlanVersionModel planVersion;
    private final List<LeafChargeNode> leafNodes;
    private final MinimumCommitmentNode commitmentNode;
    private Money subtotalBeforeCommitment;
    private BigDecimal preRoundingTotal = BigDecimal.ZERO;
    private Money finalTotal;

    public PlanChargeComposite(
            PricingPlanVersionModel planVersion,
            List<LeafChargeNode> leafNodes,
            MinimumCommitmentNode commitmentNode
    ) {
        this.planVersion = planVersion;
        this.leafNodes = List.copyOf(leafNodes);
        this.commitmentNode = commitmentNode;
    }

    public List<ChargeCalculationOutcomeHolder> evaluateAll() {
        CurrencyCode currency = planVersion.currency();
        Money runningSubtotal = Money.zero(currency);
        BigDecimal runningPreRounding = BigDecimal.ZERO;
        List<ChargeCalculationOutcomeHolder> results = new ArrayList<>(leafNodes.size());

        for (LeafChargeNode leaf : leafNodes) {
            var outcome = leaf.evaluate();
            outcome.finalAmount().validateCurrencyCompatibility(currency);
            runningSubtotal = runningSubtotal.add(outcome.finalAmount());
            runningPreRounding = runningPreRounding.add(outcome.preRoundingAmount(), Money.INTERMEDIATE_CONTEXT);
            results.add(new ChargeCalculationOutcomeHolder(leaf.component().sortOrder(), outcome));
        }

        this.subtotalBeforeCommitment = runningSubtotal;
        this.preRoundingTotal = runningPreRounding;

        if (commitmentNode != null) {
            this.finalTotal = commitmentNode.applyOverSubtotal(runningSubtotal);
        } else {
            this.finalTotal = runningSubtotal;
        }
        return results;
    }

    public PricingPlanVersionModel planVersion() {
        return planVersion;
    }

    public List<LeafChargeNode> leafNodes() {
        return leafNodes;
    }

    public MinimumCommitmentNode commitmentNode() {
        return commitmentNode;
    }

    public Money subtotalBeforeCommitment() {
        return subtotalBeforeCommitment;
    }

    public BigDecimal preRoundingTotal() {
        return preRoundingTotal;
    }

    public Money finalTotal() {
        return finalTotal;
    }

    @Override
    public void accept(PricingBreakdownVisitor visitor) {
        visitor.visitPlanComposite(this);
        for (LeafChargeNode leaf : leafNodes) {
            leaf.accept(visitor);
        }
        if (commitmentNode != null) {
            commitmentNode.accept(visitor);
        }
    }

    public record ChargeCalculationOutcomeHolder(
            int sortOrder,
            com.meterflow.catalogue.api.ChargeCalculationOutcome outcome
    ) {
    }
}
