package com.meterflow.catalogue.domain;

/**
 * Composite tree node interface enabling uniform pricing evaluation and Visitor explanation.
 */
public interface PricingTreeNode {

    void accept(PricingBreakdownVisitor visitor);
}
