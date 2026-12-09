package com.meterflow.catalogue.domain;

/**
 * Visitor contract separating calculation execution from explanation/trace assembly.
 */
public interface PricingBreakdownVisitor {

    void visitPlanComposite(PlanChargeComposite composite);

    void visitLeafCharge(LeafChargeNode leafNode);

    void visitMinimumCommitment(MinimumCommitmentNode commitmentNode);
}
