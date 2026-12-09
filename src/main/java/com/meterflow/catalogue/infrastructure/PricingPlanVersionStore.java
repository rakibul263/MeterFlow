package com.meterflow.catalogue.infrastructure;

import com.meterflow.catalogue.api.ChargeCalculationOutcome;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.FreeAllowanceSpec;
import com.meterflow.catalogue.api.MinimumCommitmentScope;
import com.meterflow.catalogue.api.MinimumCommitmentSpec;
import com.meterflow.catalogue.api.TierAllocationTrace;
import com.meterflow.catalogue.api.TierSpec;
import com.meterflow.catalogue.domain.CatalogueErrorCode;
import com.meterflow.catalogue.domain.CatalogueException;
import com.meterflow.catalogue.domain.PricingComponentModel;
import com.meterflow.catalogue.domain.PricingPlanEvaluationResult;
import com.meterflow.catalogue.domain.PricingPlanVersionModel;
import com.meterflow.catalogue.infrastructure.persistence.ChargeConfigurationEntity;
import com.meterflow.catalogue.infrastructure.persistence.ChargeConfigurationJpaRepository;
import com.meterflow.catalogue.infrastructure.persistence.FreeAllowanceEntity;
import com.meterflow.catalogue.infrastructure.persistence.FreeAllowanceJpaRepository;
import com.meterflow.catalogue.infrastructure.persistence.MinimumCommitmentEntity;
import com.meterflow.catalogue.infrastructure.persistence.MinimumCommitmentJpaRepository;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationEntity;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationJpaRepository;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationLineEntity;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationLineJpaRepository;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationTierAllocationEntity;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationTierAllocationJpaRepository;
import com.meterflow.catalogue.infrastructure.persistence.PricingComponentEntity;
import com.meterflow.catalogue.infrastructure.persistence.PricingComponentJpaRepository;
import com.meterflow.catalogue.infrastructure.persistence.PricingPlanEntity;
import com.meterflow.catalogue.infrastructure.persistence.PricingPlanJpaRepository;
import com.meterflow.catalogue.infrastructure.persistence.PricingPlanVersionEntity;
import com.meterflow.catalogue.infrastructure.persistence.PricingPlanVersionJpaRepository;
import com.meterflow.catalogue.infrastructure.persistence.TierDefinitionEntity;
import com.meterflow.catalogue.infrastructure.persistence.TierDefinitionJpaRepository;
import com.meterflow.shared.api.UuidV7Generator;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Persistence mapper and N+1-free batch loader for plan versions and calculation traces.
 */
@Component
public class PricingPlanVersionStore {

    private final PricingPlanJpaRepository planRepository;
    private final PricingPlanVersionJpaRepository versionRepository;
    private final PricingComponentJpaRepository componentRepository;
    private final ChargeConfigurationJpaRepository configRepository;
    private final TierDefinitionJpaRepository tierRepository;
    private final FreeAllowanceJpaRepository allowanceRepository;
    private final MinimumCommitmentJpaRepository commitmentRepository;
    private final PricingCalculationJpaRepository calculationRepository;
    private final PricingCalculationLineJpaRepository calculationLineRepository;
    private final PricingCalculationTierAllocationJpaRepository calculationTierRepository;
    private final PricingPlanVersionCache cache;

    public PricingPlanVersionStore(
            PricingPlanJpaRepository planRepository,
            PricingPlanVersionJpaRepository versionRepository,
            PricingComponentJpaRepository componentRepository,
            ChargeConfigurationJpaRepository configRepository,
            TierDefinitionJpaRepository tierRepository,
            FreeAllowanceJpaRepository allowanceRepository,
            MinimumCommitmentJpaRepository commitmentRepository,
            PricingCalculationJpaRepository calculationRepository,
            PricingCalculationLineJpaRepository calculationLineRepository,
            PricingCalculationTierAllocationJpaRepository calculationTierRepository,
            PricingPlanVersionCache cache
    ) {
        this.planRepository = planRepository;
        this.versionRepository = versionRepository;
        this.componentRepository = componentRepository;
        this.configRepository = configRepository;
        this.tierRepository = tierRepository;
        this.allowanceRepository = allowanceRepository;
        this.commitmentRepository = commitmentRepository;
        this.calculationRepository = calculationRepository;
        this.calculationLineRepository = calculationLineRepository;
        this.calculationTierRepository = calculationTierRepository;
        this.cache = cache;
    }

    public PricingPlanVersionModel loadPlanVersion(UUID organizationId, UUID versionId) {
        return cache.getPublished(organizationId, versionId)
                .orElseGet(() -> {
                    PricingPlanVersionEntity versionEntity = versionRepository.findByIdAndOrganizationId(versionId, organizationId)
                            .orElseThrow(() -> new CatalogueException(
                                    CatalogueErrorCode.PLAN_VERSION_NOT_FOUND,
                                    "Pricing plan version not found."
                            ));
                    PricingPlanEntity planEntity = planRepository.findByIdAndOrganizationId(versionEntity.getPricingPlanId(), organizationId)
                            .orElseThrow(() -> new CatalogueException(
                                    CatalogueErrorCode.PLAN_NOT_FOUND,
                                    "Parent pricing plan not found."
                            ));
                    PricingPlanVersionModel model = assembleModel(planEntity, versionEntity);
                    cache.putIfPublished(model);
                    return model;
                });
    }

    public PricingPlanVersionModel assembleModel(PricingPlanEntity plan, PricingPlanVersionEntity version) {
        List<PricingComponentEntity> componentEntities =
                componentRepository.findByPricingPlanVersionIdOrderBySortOrderAsc(version.getId());
        List<UUID> componentIds = componentEntities.stream().map(PricingComponentEntity::getId).toList();

        Map<UUID, ChargeConfigurationEntity> configByCompId = componentIds.isEmpty()
                ? Map.of()
                : configRepository.findByPricingComponentIdIn(componentIds).stream()
                        .collect(Collectors.toMap(ChargeConfigurationEntity::getPricingComponentId, c -> c));

        Map<UUID, List<TierDefinitionEntity>> tiersByCompId = componentIds.isEmpty()
                ? Map.of()
                : tierRepository.findByPricingComponentIdInOrderByTierIndexAsc(componentIds).stream()
                        .collect(Collectors.groupingBy(TierDefinitionEntity::getPricingComponentId));

        Map<UUID, FreeAllowanceEntity> allowanceByCompId = componentIds.isEmpty()
                ? Map.of()
                : allowanceRepository.findByPricingComponentIdIn(componentIds).stream()
                        .collect(Collectors.toMap(FreeAllowanceEntity::getPricingComponentId, a -> a));

        List<MinimumCommitmentEntity> commitments = commitmentRepository.findByPricingPlanVersionId(version.getId());
        MinimumCommitmentSpec planCommitment = null;
        Map<UUID, MinimumCommitmentSpec> componentCommitments = new LinkedHashMap<>();

        for (MinimumCommitmentEntity mc : commitments) {
            MinimumCommitmentSpec spec = new MinimumCommitmentSpec(
                    mc.getScope(), mc.getMinimumAmount(), mc.getCurrency());
            if (mc.getScope() == MinimumCommitmentScope.PLAN_LEVEL) {
                planCommitment = spec;
            } else if (mc.getPricingComponentId() != null) {
                componentCommitments.put(mc.getPricingComponentId(), spec);
            }
        }

        List<PricingComponentModel> components = new ArrayList<>(componentEntities.size());
        for (PricingComponentEntity comp : componentEntities) {
            ChargeConfigurationEntity cfgEntity = configByCompId.get(comp.getId());
            ChargeConfigurationSpec cfgSpec = cfgEntity != null
                    ? new ChargeConfigurationSpec(
                            cfgEntity.getCurrency(),
                            cfgEntity.getFlatAmount(),
                            cfgEntity.getUnitPrice(),
                            cfgEntity.getPackageSize(),
                            cfgEntity.getPackagePrice(),
                            cfgEntity.getPackageRoundingPolicy(),
                            cfgEntity.getSeatPrice(),
                            cfgEntity.isIntegerSeatsOnly(),
                            cfgEntity.getConfigJson()
                    )
                    : new ChargeConfigurationSpec(
                            version.getCurrency(), null, null, null, null, null, null, true, Map.of());

            List<TierSpec> tierSpecs = tiersByCompId.getOrDefault(comp.getId(), List.of()).stream()
                    .map(t -> new TierSpec(
                            t.getTierIndex(), t.getLowerBound(), t.getUpperBound(), t.getUnitPrice(), t.getFlatFee()))
                    .toList();

            FreeAllowanceEntity allowEntity = allowanceByCompId.get(comp.getId());
            FreeAllowanceSpec allowanceSpec = allowEntity != null
                    ? new FreeAllowanceSpec(
                            allowEntity.getAllowanceQuantity(),
                            allowEntity.getWindowGranularity(),
                            allowEntity.isRolloverAllowed())
                    : null;

            components.add(new PricingComponentModel(
                    comp.getId(),
                    comp.getSortOrder(),
                    comp.getDisplayName(),
                    comp.getDescription(),
                    comp.getChargeType(),
                    comp.getMetricId(),
                    comp.getMetricCode(),
                    comp.isProratable(),
                    comp.isTaxable(),
                    cfgSpec,
                    tierSpecs,
                    allowanceSpec,
                    componentCommitments.get(comp.getId())
            ));
        }

        return new PricingPlanVersionModel(
                version.getId(),
                version.getPricingPlanId(),
                version.getOrganizationId(),
                plan.getCode(),
                plan.getName(),
                version.getVersionNumber(),
                version.getStatus(),
                version.getBillingCycle(),
                version.getCurrency(),
                version.getEffectiveFrom(),
                version.getPublishedAt(),
                version.getArchivedAt(),
                planCommitment,
                components
        );
    }

    public void replaceVersionGraph(PricingPlanVersionEntity version, List<PricingComponentModel> components, MinimumCommitmentSpec planCommitment, Instant now) {
        commitmentRepository.deleteByPricingPlanVersionId(version.getId());
        commitmentRepository.flush();
        componentRepository.deleteByPricingPlanVersionId(version.getId());
        componentRepository.flush();

        List<PricingComponentEntity> compEntities = new ArrayList<>(components.size());
        List<ChargeConfigurationEntity> cfgEntities = new ArrayList<>(components.size());
        List<TierDefinitionEntity> tierEntities = new ArrayList<>();
        List<FreeAllowanceEntity> allowEntities = new ArrayList<>();
        List<MinimumCommitmentEntity> commitmentEntities = new ArrayList<>();

        for (PricingComponentModel comp : components) {
            compEntities.add(new PricingComponentEntity(
                    comp.id(),
                    version.getOrganizationId(),
                    version.getId(),
                    comp.chargeType(),
                    comp.metricId(),
                    comp.metricCode(),
                    comp.displayName(),
                    comp.description(),
                    comp.sortOrder(),
                    comp.proratable(),
                    comp.taxable(),
                    now
            ));

            ChargeConfigurationSpec cfg = comp.configuration();
            cfgEntities.add(new ChargeConfigurationEntity(
                    UuidV7Generator.next(),
                    comp.id(),
                    cfg.currency(),
                    cfg.flatAmount(),
                    cfg.unitPrice(),
                    cfg.packageSize(),
                    cfg.packagePrice(),
                    cfg.packageRoundingPolicy(),
                    cfg.seatPrice(),
                    cfg.integerSeatsOnly(),
                    cfg.customConfig()
            ));

            for (TierSpec tier : comp.tiers()) {
                tierEntities.add(new TierDefinitionEntity(
                        UuidV7Generator.next(),
                        comp.id(),
                        tier.tierIndex(),
                        tier.lowerBound(),
                        tier.upperBound(),
                        tier.unitPrice(),
                        tier.flatFee() != null ? tier.flatFee() : BigDecimal.ZERO
                ));
            }

            if (comp.freeAllowance() != null) {
                allowEntities.add(new FreeAllowanceEntity(
                        UuidV7Generator.next(),
                        comp.id(),
                        comp.freeAllowance().allowanceQuantity(),
                        comp.freeAllowance().windowGranularity(),
                        comp.freeAllowance().rolloverAllowed()
                ));
            }

            if (comp.minimumCommitment() != null) {
                commitmentEntities.add(new MinimumCommitmentEntity(
                        UuidV7Generator.next(),
                        version.getId(),
                        comp.id(),
                        MinimumCommitmentScope.COMPONENT_LEVEL,
                        comp.minimumCommitment().minimumAmount(),
                        comp.minimumCommitment().currency()
                ));
            }
        }

        if (planCommitment != null) {
            commitmentEntities.add(new MinimumCommitmentEntity(
                    UuidV7Generator.next(),
                    version.getId(),
                    null,
                    MinimumCommitmentScope.PLAN_LEVEL,
                    planCommitment.minimumAmount(),
                    planCommitment.currency()
            ));
        }

        componentRepository.saveAll(compEntities);
        configRepository.saveAll(cfgEntities);
        if (!tierEntities.isEmpty()) {
            tierRepository.saveAll(tierEntities);
        }
        if (!allowEntities.isEmpty()) {
            allowanceRepository.saveAll(allowEntities);
        }
        if (!commitmentEntities.isEmpty()) {
            commitmentRepository.saveAll(commitmentEntities);
        }
    }

    public PricingCalculationEntity persistCalculation(
            PricingPlanEvaluationResult result,
            UUID actorUserId,
            Instant calculatedAt
    ) {
        UUID calcId = UuidV7Generator.next();
        PricingCalculationEntity header = new PricingCalculationEntity(
                calcId,
                result.organizationId(),
                result.customerId(),
                result.pricingPlanId(),
                result.pricingPlanVersionId(),
                result.planCode(),
                result.planName(),
                result.versionNumber(),
                result.currency(),
                result.pricingPeriod().granularity(),
                result.pricingPeriod().windowStart(),
                result.pricingPeriod().windowEnd(),
                result.subtotalBeforeCommitment().amount(),
                result.planMinimumCommitmentAmount(),
                result.commitmentTopUpAmount().amount(),
                result.preRoundingTotal(),
                result.finalTotalAmount().amount(),
                result.roundingMode(),
                result.traceSummary(),
                actorUserId,
                calculatedAt
        );
        calculationRepository.save(header);

        List<PricingCalculationLineEntity> lineEntities = new ArrayList<>(result.lines().size());
        List<PricingCalculationTierAllocationEntity> tierEntities = new ArrayList<>();

        for (PricingPlanEvaluationResult.LineWithOrder holder : result.lines()) {
            ChargeCalculationOutcome line = holder.outcome();
            UUID lineId = UuidV7Generator.next();

            Map<String, Object> lineTrace = new LinkedHashMap<>();
            lineTrace.put("formulaSummary", line.formulaSummary());
            lineTrace.put("roundingMode", line.roundingMode());
            lineTrace.put("details", line.extraDetails());

            lineEntities.add(new PricingCalculationLineEntity(
                    lineId,
                    calcId,
                    line.componentId(),
                    holder.sortOrder(),
                    line.componentName(),
                    line.chargeType(),
                    line.metricId(),
                    line.metricCode(),
                    line.aggregationId(),
                    line.aggregationRevision(),
                    line.originalQuantity(),
                    line.freeAllowanceQuantity(),
                    line.consumedAllowanceQuantity(),
                    line.billableQuantity(),
                    line.appliedUnitPrice(),
                    line.packageSize(),
                    line.packageRoundingPolicy(),
                    line.packagesCharged(),
                    line.minimumCommitmentAmount(),
                    line.commitmentTopUpAmount(),
                    line.preRoundingAmount(),
                    line.finalAmount().amount(),
                    line.finalAmount().currency(),
                    line.roundingMode(),
                    lineTrace
            ));

            for (TierAllocationTrace tier : line.tierAllocations()) {
                tierEntities.add(new PricingCalculationTierAllocationEntity(
                        UuidV7Generator.next(),
                        lineId,
                        tier.tierIndex(),
                        tier.lowerBound(),
                        tier.upperBound(),
                        tier.unitPrice(),
                        tier.flatFee(),
                        tier.allocatedQuantity(),
                        tier.tierAmount(),
                        tier.selected()
                ));
            }
        }

        calculationLineRepository.saveAll(lineEntities);
        if (!tierEntities.isEmpty()) {
            calculationTierRepository.saveAll(tierEntities);
        }
        return header;
    }
}
