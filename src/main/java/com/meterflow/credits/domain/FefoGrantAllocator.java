package com.meterflow.credits.domain;

import com.meterflow.credits.api.CreditGrantStatus;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Deterministic First-Expiring-First-Out (FEFO) credit grant allocator.
 * Order: expiring grants sorted by {@code expiresAt ASC}, followed by non-expiring grants,
 * breaking equal-expiration ties deterministically by oldest {@code createdAt ASC, grantId ASC}.
 */
@Component
public class FefoGrantAllocator {

    private static final Comparator<EligibleGrant> FEFO_COMPARATOR = Comparator
            .comparing((EligibleGrant g) -> g.expiresAt() == null)
            .thenComparing(EligibleGrant::expiresAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(EligibleGrant::createdAt)
            .thenComparing(EligibleGrant::grantId);

    public AllocationPlan allocate(
            CurrencyCode currency,
            Money requestedAmount,
            List<EligibleGrant> grants,
            Instant now
    ) {
        Objects.requireNonNull(currency, "currency is required");
        Objects.requireNonNull(requestedAmount, "requestedAmount is required");
        Objects.requireNonNull(now, "now is required");
        requestedAmount.validateCurrencyCompatibility(currency);
        if (requestedAmount.isZero() || requestedAmount.isNegative()) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_CREDIT_AMOUNT,
                    "Credit allocation amount must be strictly positive."
            );
        }

        List<EligibleGrant> spendable = grants == null ? List.of() : grants.stream()
                .filter(g -> g.status() == CreditGrantStatus.ACTIVE)
                .filter(g -> g.expiresAt() == null || g.expiresAt().isAfter(now))
                .filter(g -> !g.remainingAmount().isZero() && !g.remainingAmount().isNegative())
                .sorted(FEFO_COMPARATOR)
                .toList();

        Money totalSpendable = Money.zero(currency);
        for (EligibleGrant g : spendable) {
            totalSpendable = totalSpendable.add(g.remainingAmount());
        }
        if (totalSpendable.compareTo(requestedAmount) < 0) {
            throw new CreditsException(
                    CreditsErrorCode.INSUFFICIENT_CREDIT_BALANCE,
                    "Non-expired available credit balance (" + totalSpendable
                            + ") is less than requested application (" + requestedAmount + ")."
            );
        }

        Money remainingToAllocate = requestedAmount;
        List<AllocatedSlice> slices = new ArrayList<>();
        for (EligibleGrant g : spendable) {
            if (remainingToAllocate.isZero()) {
                break;
            }
            Money take = g.remainingAmount().compareTo(remainingToAllocate) >= 0
                    ? remainingToAllocate
                    : g.remainingAmount();
            slices.add(new AllocatedSlice(g.grantId(), take));
            remainingToAllocate = remainingToAllocate.subtract(take);
        }

        return new AllocationPlan(requestedAmount, List.copyOf(slices));
    }

    public record EligibleGrant(
            UUID grantId,
            CurrencyCode currency,
            Money remainingAmount,
            Instant expiresAt,
            Instant createdAt,
            CreditGrantStatus status
    ) {
    }

    public record AllocatedSlice(UUID grantId, Money allocatedAmount) {
    }

    public record AllocationPlan(Money totalAllocated, List<AllocatedSlice> slices) {
    }
}
