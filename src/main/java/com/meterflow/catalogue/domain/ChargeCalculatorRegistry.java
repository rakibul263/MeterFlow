package com.meterflow.catalogue.domain;

import com.meterflow.catalogue.api.ChargeCalculator;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Open/Closed registry collecting all {@link ChargeCalculator} Spring beans by charge type key.
 * Enables new charge strategies to plug in automatically without editing dispatch code.
 */
@Component
public class ChargeCalculatorRegistry {

    private final Map<String, ChargeCalculator> calculators;

    public ChargeCalculatorRegistry(List<ChargeCalculator> registeredCalculators) {
        Map<String, ChargeCalculator> index = new HashMap<>();
        if (registeredCalculators != null) {
            for (ChargeCalculator calculator : registeredCalculators) {
                String rawType = calculator.supportedChargeType();
                if (rawType == null || rawType.isBlank()) {
                    throw new IllegalStateException("ChargeCalculator must declare a non-blank supportedChargeType(): "
                            + calculator.getClass().getName());
                }
                String key = normalizeKey(rawType);
                ChargeCalculator existing = index.putIfAbsent(key, calculator);
                if (existing != null) {
                    throw new IllegalStateException("Duplicate ChargeCalculator registration for chargeType='"
                            + key + "': " + existing.getClass().getName() + " vs " + calculator.getClass().getName());
                }
            }
        }
        this.calculators = Map.copyOf(index);
    }

    public boolean supports(String chargeType) {
        return chargeType != null && !chargeType.isBlank() && calculators.containsKey(normalizeKey(chargeType));
    }

    public ChargeCalculator getCalculator(String chargeType) {
        if (chargeType == null || chargeType.isBlank()) {
            throw new CatalogueException(
                    CatalogueErrorCode.UNSUPPORTED_CHARGE_TYPE,
                    "chargeType is required."
            );
        }
        String normalized = normalizeKey(chargeType);
        ChargeCalculator calculator = calculators.get(normalized);
        if (calculator == null) {
            throw new CatalogueException(
                    CatalogueErrorCode.UNSUPPORTED_CHARGE_TYPE,
                    "No ChargeCalculator registered for chargeType='" + normalized + "'."
            );
        }
        return calculator;
    }

    public Set<String> supportedChargeTypes() {
        return calculators.keySet();
    }

    public static String normalizeKey(String chargeType) {
        return chargeType.trim().toUpperCase(Locale.ROOT);
    }
}
