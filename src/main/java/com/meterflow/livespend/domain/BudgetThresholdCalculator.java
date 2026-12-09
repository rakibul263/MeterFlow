package com.meterflow.livespend.domain;

import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Pure domain calculator for budget consumption percentage, remaining headroom,
 * threshold normalization, and deterministic ascending threshold crossing detection.
 */
@Component
public class BudgetThresholdCalculator {

    public static final List<Integer> DEFAULT_THRESHOLDS = List.of(50, 80, 100);
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final int PERCENTAGE_SCALE = 4;

    public List<Integer> normalizeThresholds(List<Integer> rawThresholds) {
        if (rawThresholds == null) {
            return DEFAULT_THRESHOLDS;
        }
        if (rawThresholds.isEmpty()) {
            throw new LiveSpendException(
                    LiveSpendErrorCode.INVALID_BUDGET_CONFIGURATION,
                    "Budget thresholds cannot be empty."
            );
        }
        Set<Integer> sortedUnique = new TreeSet<>();
        for (Integer value : rawThresholds) {
            if (value == null || value < 1 || value > 1000) {
                throw new LiveSpendException(
                        LiveSpendErrorCode.INVALID_BUDGET_CONFIGURATION,
                        "Each budget threshold must be between 1 and 1000 percent."
                );
            }
            if (!sortedUnique.add(value)) {
                throw new LiveSpendException(
                        LiveSpendErrorCode.INVALID_BUDGET_CONFIGURATION,
                        "Duplicate threshold value specified: " + value + "%."
                );
            }
        }
        return List.copyOf(sortedUnique);
    }

    public BigDecimal clampConsumedAmount(BigDecimal rawConsumed, CurrencyCode currency) {
        BigDecimal effective = (rawConsumed == null || rawConsumed.compareTo(BigDecimal.ZERO) < 0)
                ? BigDecimal.ZERO
                : rawConsumed;
        return Money.of(effective, currency).amount();
    }

    public BigDecimal computeConsumptionPercentage(BigDecimal consumedAmount, BigDecimal budgetAmount) {
        if (budgetAmount == null || budgetAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new LiveSpendException(
                    LiveSpendErrorCode.INVALID_BUDGET_CONFIGURATION,
                    "Budget amount must be strictly greater than zero."
            );
        }
        BigDecimal effectiveConsumed = (consumedAmount == null || consumedAmount.compareTo(BigDecimal.ZERO) < 0)
                ? BigDecimal.ZERO
                : consumedAmount;
        if (effectiveConsumed.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO.setScale(PERCENTAGE_SCALE, RoundingMode.HALF_EVEN);
        }
        return effectiveConsumed
                .multiply(ONE_HUNDRED, Money.INTERMEDIATE_CONTEXT)
                .divide(budgetAmount, PERCENTAGE_SCALE, RoundingMode.HALF_EVEN);
    }

    public BigDecimal computeRemainingBudget(BigDecimal budgetAmount, BigDecimal consumedAmount, CurrencyCode currency) {
        if (budgetAmount == null || budgetAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new LiveSpendException(
                    LiveSpendErrorCode.INVALID_BUDGET_CONFIGURATION,
                    "Budget amount must be strictly greater than zero."
            );
        }
        Money limit = Money.of(budgetAmount, currency);
        Money consumed = Money.of(clampConsumedAmount(consumedAmount, currency), currency);
        if (limit.compareTo(consumed) <= 0) {
            return Money.zero(currency).amount();
        }
        return limit.subtract(consumed).amount();
    }

    public List<Integer> findCrossedThresholdsAscending(
            List<Integer> configuredThresholds,
            BigDecimal consumptionPercentage,
            Set<Integer> alreadyTriggeredThresholds
    ) {
        if (configuredThresholds == null || configuredThresholds.isEmpty() || consumptionPercentage == null) {
            return List.of();
        }
        Set<Integer> triggered = alreadyTriggeredThresholds == null ? Set.of() : alreadyTriggeredThresholds;
        return configuredThresholds.stream()
                .distinct()
                .sorted()
                .filter(threshold -> consumptionPercentage.compareTo(BigDecimal.valueOf(threshold)) >= 0)
                .filter(threshold -> !triggered.contains(threshold))
                .toList();
    }
}
