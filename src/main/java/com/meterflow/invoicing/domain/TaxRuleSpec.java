package com.meterflow.invoicing.domain;

import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.invoicing.api.TaxCategoryScope;
import com.meterflow.invoicing.api.TaxType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Pure domain representation of an effective-dated configurable tax/VAT rule.
 */
public record TaxRuleSpec(
        UUID id,
        UUID organizationId,
        String code,
        String name,
        TaxType taxType,
        BigDecimal ratePercent,
        TaxCalculationMode calculationMode,
        TaxCategoryScope appliesToCategory,
        int priorityOrder,
        Instant effectiveFrom,
        Instant effectiveTo,
        boolean active
) {
    public TaxRuleSpec {
        Objects.requireNonNull(id, "id is required");
        Objects.requireNonNull(organizationId, "organizationId is required");
        Objects.requireNonNull(code, "code is required");
        Objects.requireNonNull(name, "name is required");
        Objects.requireNonNull(taxType, "taxType is required");
        Objects.requireNonNull(ratePercent, "ratePercent is required");
        Objects.requireNonNull(calculationMode, "calculationMode is required");
        Objects.requireNonNull(appliesToCategory, "appliesToCategory is required");
        Objects.requireNonNull(effectiveFrom, "effectiveFrom is required");
        if (ratePercent.compareTo(BigDecimal.ZERO) < 0 || ratePercent.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVALID_TAX_CONFIGURATION,
                    "Tax ratePercent must be within [0, 100]."
            );
        }
        if (effectiveTo != null && !effectiveTo.isAfter(effectiveFrom)) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVALID_TAX_CONFIGURATION,
                    "Tax rule effectiveTo must be strictly after effectiveFrom."
            );
        }
        if (priorityOrder < 1) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVALID_TAX_CONFIGURATION,
                    "Tax rule priorityOrder must be >= 1."
            );
        }
    }

    public boolean isEffectiveAt(Instant timestamp) {
        if (!active || timestamp == null) {
            return false;
        }
        boolean startsOk = !timestamp.isBefore(effectiveFrom);
        boolean endsOk = effectiveTo == null || timestamp.isBefore(effectiveTo);
        return startsOk && endsOk;
    }
}
