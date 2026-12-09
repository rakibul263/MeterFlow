package com.meterflow.catalogue.domain;

import com.meterflow.catalogue.api.ChargeCalculationContext;
import com.meterflow.catalogue.api.ChargeCalculationOutcome;
import com.meterflow.catalogue.api.ChargeCalculator;

/**
 * Composite leaf evaluating a single configured component through its {@link ChargeCalculator}.
 */
public final class LeafChargeNode implements PricingTreeNode {

    private final PricingComponentModel component;
    private final ChargeCalculationContext context;
    private final ChargeCalculator calculator;
    private ChargeCalculationOutcome outcome;

    public LeafChargeNode(
            PricingComponentModel component,
            ChargeCalculationContext context,
            ChargeCalculator calculator
    ) {
        this.component = component;
        this.context = context;
        this.calculator = calculator;
    }

    public ChargeCalculationOutcome evaluate() {
        this.outcome = calculator.calculate(context);
        return outcome;
    }

    public PricingComponentModel component() {
        return component;
    }

    public ChargeCalculationOutcome outcome() {
        return outcome;
    }

    @Override
    public void accept(PricingBreakdownVisitor visitor) {
        visitor.visitLeafCharge(this);
    }
}
