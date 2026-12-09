package com.meterflow.invoicing.application;

import com.meterflow.invoicing.api.EstimatedTaxLineResponse;
import com.meterflow.invoicing.api.TaxEstimateResponse;
import com.meterflow.invoicing.api.TaxEstimationApi;
import com.meterflow.invoicing.api.TaxableLineInput;
import com.meterflow.invoicing.domain.InvoiceLineDraft;
import com.meterflow.invoicing.domain.InvoicingException;
import com.meterflow.invoicing.domain.TaxCalculationResult;
import com.meterflow.invoicing.domain.TaxCalculator;
import com.meterflow.invoicing.domain.TaxRuleSpec;
import com.meterflow.invoicing.infrastructure.persistence.TaxRuleJpaRepository;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Read-only adapter exposing Phase 7's {@link TaxCalculator} and effective-dated tax rules
 * to downstream live-spend estimation without duplicating tax logic or mutating invoice rows.
 */
@Service
public class TaxEstimationService implements TaxEstimationApi {

    private final TaxRuleJpaRepository taxRuleRepository;
    private final TaxCalculator taxCalculator;

    public TaxEstimationService(TaxRuleJpaRepository taxRuleRepository, TaxCalculator taxCalculator) {
        this.taxRuleRepository = taxRuleRepository;
        this.taxCalculator = taxCalculator;
    }

    @Override
    @Transactional(readOnly = true)
    public TaxEstimateResponse estimateTax(
            UUID organizationId,
            Instant referenceTimestamp,
            CurrencyCode currency,
            List<TaxableLineInput> lines
    ) {
        Objects.requireNonNull(organizationId, "organizationId is required");
        Objects.requireNonNull(referenceTimestamp, "referenceTimestamp is required");
        Objects.requireNonNull(currency, "currency is required");

        List<TaxableLineInput> safeLines = lines == null ? List.of() : lines;
        List<InvoiceLineDraft> drafts = new ArrayList<>(safeLines.size());
        Money rawGrossSum = Money.zero(currency);

        int idx = 1;
        for (TaxableLineInput input : safeLines) {
            Money lineMoney = Money.of(
                    input.grossAmount() != null ? input.grossAmount() : BigDecimal.ZERO,
                    currency
            );
            rawGrossSum = rawGrossSum.add(lineMoney);
            drafts.add(new InvoiceLineDraft(
                    UUID.randomUUID(),
                    idx++,
                    input.lineType(),
                    input.description() != null && !input.description().isBlank()
                            ? input.description()
                            : "Charge Line",
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    lineMoney,
                    input.taxable(),
                    Money.zero(currency),
                    lineMoney,
                    Map.of()
            ));
        }

        List<TaxRuleSpec> rules = taxRuleRepository.findActiveEffectiveAt(organizationId, referenceTimestamp).stream()
                .map(InvoicingMapper::toTaxRuleSpec)
                .toList();

        if (rules.isEmpty()) {
            return new TaxEstimateResponse(
                    true,
                    currency,
                    referenceTimestamp,
                    rawGrossSum.amount(),
                    Money.zero(currency).amount(),
                    rawGrossSum.amount(),
                    List.of(),
                    "No active tax rules effective at reference timestamp."
            );
        }

        try {
            TaxCalculationResult calcResult = taxCalculator.calculate(drafts, rules, referenceTimestamp, currency);
            Money subtotal = rawGrossSum.subtract(calcResult.totalInclusiveExtractedTax());
            Money taxTotal = calcResult.totalTaxAmount();
            Money grandTotal = subtotal.add(taxTotal);

            List<EstimatedTaxLineResponse> responseLines = calcResult.taxLines().stream()
                    .map(tl -> new EstimatedTaxLineResponse(
                            tl.taxRuleId(),
                            tl.taxRuleCodeSnapshot(),
                            tl.taxNameSnapshot(),
                            tl.taxTypeSnapshot(),
                            tl.ratePercentSnapshot(),
                            tl.calculationModeSnapshot(),
                            tl.applicableCategory(),
                            tl.taxableBasisAmount().amount(),
                            tl.taxAmount().amount()
                    ))
                    .toList();

            return new TaxEstimateResponse(
                    true,
                    currency,
                    referenceTimestamp,
                    subtotal.amount(),
                    taxTotal.amount(),
                    grandTotal.amount(),
                    responseLines,
                    "Estimated using active organization tax rules."
            );
        } catch (InvoicingException ex) {
            return new TaxEstimateResponse(
                    false,
                    currency,
                    referenceTimestamp,
                    rawGrossSum.amount(),
                    Money.zero(currency).amount(),
                    rawGrossSum.amount(),
                    List.of(),
                    "Tax cannot be determined unambiguously: " + ex.getMessage()
            );
        }
    }
}
