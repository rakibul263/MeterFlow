package com.meterflow.invoicing.domain;

import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.invoicing.api.TaxCategoryScope;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Pure effective-dated tax/VAT calculator supporting EXCLUSIVE and INCLUSIVE modes
 * using DECIMAL128 intermediates and single-point HALF_EVEN minor-unit rounding per rule (ADR-004).
 */
@Component
public class TaxCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public TaxCalculationResult calculate(
            List<InvoiceLineDraft> lines,
            List<TaxRuleSpec> candidateRules,
            Instant referenceTimestamp,
            CurrencyCode currency
    ) {
        Objects.requireNonNull(lines, "lines is required");
        Objects.requireNonNull(referenceTimestamp, "referenceTimestamp is required");
        Objects.requireNonNull(currency, "currency is required");

        if (candidateRules == null || candidateRules.isEmpty()) {
            Money zero = Money.zero(currency);
            return new TaxCalculationResult(zero, zero, zero, List.of());
        }

        List<TaxRuleSpec> effectiveRules = candidateRules.stream()
                .filter(rule -> rule.isEffectiveAt(referenceTimestamp))
                .sorted(Comparator.comparingInt(TaxRuleSpec::priorityOrder)
                        .thenComparing(TaxRuleSpec::code)
                        .thenComparing(TaxRuleSpec::id))
                .toList();

        if (effectiveRules.isEmpty()) {
            Money zero = Money.zero(currency);
            return new TaxCalculationResult(zero, zero, zero, List.of());
        }

        // Guard against accidental overlapping duplicate rule codes (prevents double taxation)
        Set<String> seenRuleCodes = new HashSet<>();
        boolean hasExclusive = false;
        boolean hasInclusive = false;
        for (TaxRuleSpec rule : effectiveRules) {
            if (!seenRuleCodes.add(rule.code())) {
                throw new InvoicingException(
                        InvoicingErrorCode.INVALID_TAX_CONFIGURATION,
                        "Multiple active tax rules share code '" + rule.code()
                                + "' at effective timestamp " + referenceTimestamp + "."
                );
            }
            if (rule.calculationMode() == TaxCalculationMode.EXCLUSIVE) {
                hasExclusive = true;
            } else {
                hasInclusive = true;
            }
        }
        if (hasExclusive && hasInclusive) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVALID_TAX_CONFIGURATION,
                    "Mixing EXCLUSIVE and INCLUSIVE effective tax rules on the same invoice is not permitted."
            );
        }

        List<InvoiceTaxLineSpec> taxLines = new ArrayList<>(effectiveRules.size());
        Money totalExclusive = Money.zero(currency);
        Money totalInclusive = Money.zero(currency);

        for (TaxRuleSpec rule : effectiveRules) {
            Money basis = computeTaxableBasis(lines, rule.appliesToCategory(), currency);
            Money ruleTax;
            if (!basis.amount().abs().equals(basis.amount()) || basis.isZero()) {
                ruleTax = Money.zero(currency);
                basis = basis.isNegative() ? Money.zero(currency) : basis;
            } else if (rule.calculationMode() == TaxCalculationMode.EXCLUSIVE) {
                BigDecimal rawTax = basis.amount()
                        .multiply(rule.ratePercent(), Money.INTERMEDIATE_CONTEXT)
                        .divide(HUNDRED, Money.INTERMEDIATE_CONTEXT);
                ruleTax = Money.ofNonNegative(rawTax, currency);
                totalExclusive = totalExclusive.add(ruleTax);
            } else {
                BigDecimal divisor = HUNDRED.add(rule.ratePercent(), Money.INTERMEDIATE_CONTEXT);
                BigDecimal rawExtracted = basis.amount()
                        .multiply(rule.ratePercent(), Money.INTERMEDIATE_CONTEXT)
                        .divide(divisor, Money.INTERMEDIATE_CONTEXT);
                ruleTax = Money.ofNonNegative(rawExtracted, currency);
                totalInclusive = totalInclusive.add(ruleTax);
            }

            taxLines.add(new InvoiceTaxLineSpec(
                    UUID.randomUUID(),
                    rule.id(),
                    rule.code(),
                    rule.name(),
                    rule.taxType(),
                    rule.ratePercent(),
                    rule.calculationMode(),
                    rule.appliesToCategory(),
                    basis,
                    ruleTax,
                    referenceTimestamp
            ));
        }

        Money totalTax = totalExclusive.add(totalInclusive);
        return new TaxCalculationResult(totalExclusive, totalInclusive, totalTax, taxLines);
    }

    private Money computeTaxableBasis(
            List<InvoiceLineDraft> lines,
            TaxCategoryScope categoryScope,
            CurrencyCode currency
    ) {
        Money sum = Money.zero(currency);
        for (InvoiceLineDraft line : lines) {
            line.grossAmount().validateCurrencyCompatibility(currency);
            if (line.taxable() && categoryScope.matches(line.lineType())) {
                sum = sum.add(line.grossAmount());
            }
        }
        return sum;
    }
}
