package com.meterflow.catalogue.domain;

import com.meterflow.catalogue.api.MinimumCommitmentSpec;
import com.meterflow.shared.domain.Money;

/**
 * Composite node enforcing plan-level minimum monetary commitment over aggregated component charges.
 */
public final class MinimumCommitmentNode implements PricingTreeNode {

    private final MinimumCommitmentSpec commitment;
    private Money subtotalBeforeCommitment;
    private Money topUpAmount;
    private Money finalTotal;

    public MinimumCommitmentNode(MinimumCommitmentSpec commitment) {
        this.commitment = commitment;
    }

    public Money applyOverSubtotal(Money subtotal) {
        subtotal.validateCurrencyCompatibility(commitment.currency());
        this.subtotalBeforeCommitment = subtotal;
        Money minimum = Money.ofNonNegative(commitment.minimumAmount(), commitment.currency());
        if (subtotal.compareTo(minimum) < 0) {
            this.topUpAmount = minimum.subtract(subtotal);
            this.finalTotal = minimum;
        } else {
            this.topUpAmount = Money.zero(commitment.currency());
            this.finalTotal = subtotal;
        }
        return this.finalTotal;
    }

    public MinimumCommitmentSpec commitment() {
        return commitment;
    }

    public Money subtotalBeforeCommitment() {
        return subtotalBeforeCommitment;
    }

    public Money topUpAmount() {
        return topUpAmount;
    }

    public Money finalTotal() {
        return finalTotal;
    }

    @Override
    public void accept(PricingBreakdownVisitor visitor) {
        visitor.visitMinimumCommitment(this);
    }
}
