package com.meterflow.catalogue.domain;

import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeCalculationContext;
import com.meterflow.catalogue.api.ChargeCalculator;
import com.meterflow.catalogue.api.PricingPeriod;
import com.meterflow.catalogue.api.ResolvedUsageInput;
import com.meterflow.shared.domain.Money;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Deterministic pricing calculation pipeline orchestrating configuration validation,
 * strategy dispatch, Composite tree evaluation, plan-level minimum commitment, and Visitor explanation.
 */
@Component
public class PricingCalculationEngine {

    private final ChargeCalculatorRegistry registry;
    private final PricingConfigurationValidator configurationValidator;

    public PricingCalculationEngine(
            ChargeCalculatorRegistry registry,
            PricingConfigurationValidator configurationValidator
    ) {
        this.registry = registry;
        this.configurationValidator = configurationValidator;
    }

    public PricingPlanEvaluationResult calculate(
            PricingPlanVersionModel version,
            UUID customerId,
            PricingPeriod pricingPeriod,
            Map<UUID, ResolvedUsageInput> usageByComponentId,
            boolean allowDraftPreview
    ) {
        version.assertCalculable(allowDraftPreview);
        configurationValidator.validateVersionConfiguration(version, true);

        List<PricingComponentModel> orderedComponents = version.components().stream()
                .sorted(Comparator.comparingInt(PricingComponentModel::sortOrder))
                .toList();

        List<LeafChargeNode> leafNodes = new ArrayList<>(orderedComponents.size());
        for (PricingComponentModel component : orderedComponents) {
            ChargeCalculator calculator = registry.getCalculator(component.chargeType());
            ResolvedUsageInput usageInput = usageByComponentId != null ? usageByComponentId.get(component.id()) : null;

            String normalizedType = ChargeCalculatorRegistry.normalizeKey(component.chargeType());
            if (!BuiltInChargeTypes.FLAT_FEE.equals(normalizedType)
                    && component.metricId() != null
                    && usageInput == null) {
                throw new CatalogueException(
                        CatalogueErrorCode.USAGE_AGGREGATION_NOT_FOUND,
                        "No resolved Phase 4 usage aggregation found for component '"
                                + component.displayName() + "' (metricId=" + component.metricId() + ")."
                );
            }

            ChargeCalculationContext context = ChargeCalculationContext.builder()
                    .organizationId(version.organizationId())
                    .componentId(component.id())
                    .componentName(component.displayName())
                    .chargeType(normalizedType)
                    .currency(version.currency())
                    .pricingPeriod(pricingPeriod)
                    .configuration(component.configuration())
                    .tiers(component.tiers())
                    .freeAllowance(component.freeAllowance())
                    .componentMinimumCommitment(component.minimumCommitment())
                    .usageInput(usageInput)
                    .build();

            leafNodes.add(new LeafChargeNode(component, context, calculator));
        }

        MinimumCommitmentNode commitmentNode = version.planMinimumCommitment() != null
                ? new MinimumCommitmentNode(version.planMinimumCommitment())
                : null;

        PlanChargeComposite composite = new PlanChargeComposite(version, leafNodes, commitmentNode);
        composite.evaluateAll();

        ChargeExplanationVisitor visitor = new ChargeExplanationVisitor();
        composite.accept(visitor);

        List<PricingPlanEvaluationResult.LineWithOrder> orderedLines = visitor.orderedLines().stream()
                .map(holder -> new PricingPlanEvaluationResult.LineWithOrder(holder.sortOrder(), holder.outcome()))
                .toList();

        Money topUp = commitmentNode != null
                ? commitmentNode.topUpAmount()
                : Money.zero(version.currency());

        return new PricingPlanEvaluationResult(
                version.organizationId(),
                customerId,
                version.pricingPlanId(),
                version.id(),
                version.planCode(),
                version.planName(),
                version.versionNumber(),
                version.currency(),
                pricingPeriod,
                composite.subtotalBeforeCommitment(),
                version.planMinimumCommitment() != null ? version.planMinimumCommitment().minimumAmount() : null,
                topUp,
                composite.preRoundingTotal(),
                composite.finalTotal(),
                Money.ROUNDING_MODE.name(),
                orderedLines,
                visitor.buildTraceSummary(version)
        );
    }
}
