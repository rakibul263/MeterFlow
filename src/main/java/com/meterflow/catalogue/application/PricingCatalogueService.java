package com.meterflow.catalogue.application;

import com.meterflow.catalogue.api.ChargeConfigurationRequest;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.CreatePricingPlanRequest;
import com.meterflow.catalogue.api.FreeAllowanceSpec;
import com.meterflow.catalogue.api.MinimumCommitmentRequest;
import com.meterflow.catalogue.api.MinimumCommitmentScope;
import com.meterflow.catalogue.api.MinimumCommitmentSpec;
import com.meterflow.catalogue.api.PlanCatalogueQueryApi;
import com.meterflow.catalogue.api.PricingComponentRequest;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingPlanResponse;
import com.meterflow.catalogue.api.PricingPlanStatus;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.catalogue.api.PricingPlanVersionSummaryResponse;
import com.meterflow.catalogue.api.PricingValidationResponse;
import com.meterflow.catalogue.api.PublishPlanVersionRequest;
import com.meterflow.catalogue.api.TierDefinitionRequest;
import com.meterflow.catalogue.api.TierSpec;
import com.meterflow.catalogue.api.UpsertPlanVersionRequest;
import com.meterflow.catalogue.domain.CatalogueErrorCode;
import com.meterflow.catalogue.domain.CatalogueException;
import com.meterflow.catalogue.domain.ChargeCalculatorRegistry;
import com.meterflow.catalogue.domain.PricingComponentModel;
import com.meterflow.catalogue.domain.PricingConfigurationValidator;
import com.meterflow.catalogue.domain.PricingPlanVersionModel;
import com.meterflow.catalogue.infrastructure.AggregationUsageAdapter;
import com.meterflow.catalogue.infrastructure.PricingPlanVersionCache;
import com.meterflow.catalogue.infrastructure.PricingPlanVersionStore;
import com.meterflow.catalogue.infrastructure.persistence.PricingPlanEntity;
import com.meterflow.catalogue.infrastructure.persistence.PricingPlanJpaRepository;
import com.meterflow.catalogue.infrastructure.persistence.PricingPlanVersionEntity;
import com.meterflow.catalogue.infrastructure.persistence.PricingPlanVersionJpaRepository;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.CurrencyMismatchException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Application service managing pricing plan catalogues, draft versioning,
 * immutable publish locks, archival, and configuration validation.
 */
@Service
public class PricingCatalogueService implements PlanCatalogueQueryApi {

    private final PricingPlanJpaRepository planRepository;
    private final PricingPlanVersionJpaRepository versionRepository;
    private final PricingPlanVersionStore versionStore;
    private final PricingConfigurationValidator configurationValidator;
    private final AggregationUsageAdapter aggregationUsageAdapter;
    private final PricingPlanVersionCache cache;
    private final CatalogueOrganizationContextResolver organizationContextResolver;
    private final AuditRecorder auditRecorder;
    private final ClockProvider clockProvider;
    private final PricingMetrics metrics;

    public PricingCatalogueService(
            PricingPlanJpaRepository planRepository,
            PricingPlanVersionJpaRepository versionRepository,
            PricingPlanVersionStore versionStore,
            PricingConfigurationValidator configurationValidator,
            AggregationUsageAdapter aggregationUsageAdapter,
            PricingPlanVersionCache cache,
            CatalogueOrganizationContextResolver organizationContextResolver,
            AuditRecorder auditRecorder,
            ClockProvider clockProvider,
            PricingMetrics metrics
    ) {
        this.planRepository = planRepository;
        this.versionRepository = versionRepository;
        this.versionStore = versionStore;
        this.configurationValidator = configurationValidator;
        this.aggregationUsageAdapter = aggregationUsageAdapter;
        this.cache = cache;
        this.organizationContextResolver = organizationContextResolver;
        this.auditRecorder = auditRecorder;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
    }

    @Transactional
    public PricingPlanResponse createPlan(
            String organizationHeader,
            CreatePricingPlanRequest request,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        String normalizedCode = normalizePlanCode(request.code());
        if (planRepository.existsByOrganizationIdAndCode(tenant.organizationId(), normalizedCode)) {
            throw new CatalogueException(
                    CatalogueErrorCode.PLAN_ALREADY_EXISTS,
                    "A pricing plan with code '" + normalizedCode + "' already exists in this organization."
            );
        }

        Instant now = clockProvider.now();
        PricingPlanEntity entity = new PricingPlanEntity(
                UuidV7Generator.next(),
                tenant.organizationId(),
                normalizedCode,
                request.name().trim(),
                request.description() != null ? request.description().trim() : null,
                request.currency(),
                PricingPlanStatus.ACTIVE,
                now,
                now
        );
        planRepository.save(entity);

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.organizationId(),
                "PRICING_PLAN_CREATED",
                "PRICING_PLAN",
                entity.getId(),
                Map.of("code", normalizedCode, "currency", entity.getCurrency().name()),
                clientIp
        ));

        return toPlanResponse(entity);
    }

    @Transactional(readOnly = true)
    public PagedResponse<PricingPlanResponse> listPlans(
            String organizationHeader,
            CurrencyCode currency,
            PricingPlanStatus status,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<PricingPlanEntity> rows = planRepository.searchTenantPlans(
                tenant.organizationId(), currency, status, pageable);
        return PagedResponse.from(rows.map(this::toPlanResponse));
    }

    @Transactional(readOnly = true)
    public PricingPlanResponse getPlan(String organizationHeader, UUID planId) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        PricingPlanEntity entity = planRepository.findByIdAndOrganizationId(planId, tenant.organizationId())
                .orElseThrow(() -> new CatalogueException(
                        CatalogueErrorCode.PLAN_NOT_FOUND,
                        "Pricing plan not found."
                ));
        return toPlanResponse(entity);
    }

    @Transactional
    public PricingPlanVersionResponse createDraftVersion(
            String organizationHeader,
            UUID planId,
            UpsertPlanVersionRequest request,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        PricingPlanEntity plan = planRepository.findByIdAndOrganizationId(planId, tenant.organizationId())
                .orElseThrow(() -> new CatalogueException(
                        CatalogueErrorCode.PLAN_NOT_FOUND,
                        "Pricing plan not found."
                ));
        if (plan.getStatus() == PricingPlanStatus.ARCHIVED) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_STATE_TRANSITION,
                    "Cannot create a version for an ARCHIVED pricing plan."
            );
        }

        int nextVersionNumber = versionRepository.findMaxVersionNumberByPricingPlanId(plan.getId()) + 1;
        Instant now = clockProvider.now();

        PricingPlanVersionEntity versionEntity = new PricingPlanVersionEntity(
                UuidV7Generator.next(),
                tenant.organizationId(),
                plan.getId(),
                nextVersionNumber,
                PricingPlanVersionStatus.DRAFT,
                request.billingCycle(),
                plan.getCurrency(),
                request.effectiveFrom(),
                now,
                now
        );

        PricingPlanVersionModel model = buildAndValidateModel(plan, versionEntity, request);
        versionRepository.save(versionEntity);
        versionStore.replaceVersionGraph(versionEntity, model.components(), model.planMinimumCommitment(), now);

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.organizationId(),
                "PRICING_PLAN_VERSION_CREATED",
                "PRICING_PLAN_VERSION",
                versionEntity.getId(),
                Map.of("planId", plan.getId(), "versionNumber", nextVersionNumber),
                clientIp
        ));

        return toVersionResponse(model);
    }

    @Transactional
    public PricingPlanVersionResponse updateDraftVersion(
            String organizationHeader,
            UUID planId,
            UUID versionId,
            UpsertPlanVersionRequest request,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        PricingPlanEntity plan = planRepository.findByIdAndOrganizationId(planId, tenant.organizationId())
                .orElseThrow(() -> new CatalogueException(
                        CatalogueErrorCode.PLAN_NOT_FOUND,
                        "Pricing plan not found."
                ));
        PricingPlanVersionEntity versionEntity = versionRepository
                .findByIdAndPricingPlanIdAndOrganizationId(versionId, planId, tenant.organizationId())
                .orElseThrow(() -> new CatalogueException(
                        CatalogueErrorCode.PLAN_VERSION_NOT_FOUND,
                        "Pricing plan version not found."
                ));

        if (versionEntity.getStatus() != PricingPlanVersionStatus.DRAFT) {
            throw new CatalogueException(
                    CatalogueErrorCode.PLAN_VERSION_IMMUTABLE,
                    "Published or archived pricing plan version " + versionEntity.getVersionNumber()
                            + " is immutable; create a new draft version instead."
            );
        }

        Instant now = clockProvider.now();
        versionEntity.updateDraft(request.billingCycle(), request.effectiveFrom(), now);
        PricingPlanVersionModel model = buildAndValidateModel(plan, versionEntity, request);
        versionRepository.save(versionEntity);
        versionStore.replaceVersionGraph(versionEntity, model.components(), model.planMinimumCommitment(), now);
        cache.evictAfterCommit(tenant.organizationId(), versionEntity.getId());

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.organizationId(),
                "PRICING_PLAN_VERSION_UPDATED",
                "PRICING_PLAN_VERSION",
                versionEntity.getId(),
                Map.of("planId", plan.getId(), "versionNumber", versionEntity.getVersionNumber()),
                clientIp
        ));

        return toVersionResponse(model);
    }

    @Transactional(readOnly = true)
    public PagedResponse<PricingPlanVersionSummaryResponse> listVersions(
            String organizationHeader,
            UUID planId,
            PricingPlanVersionStatus status,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        if (planRepository.findByIdAndOrganizationId(planId, tenant.organizationId()).isEmpty()) {
            throw new CatalogueException(CatalogueErrorCode.PLAN_NOT_FOUND, "Pricing plan not found.");
        }
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<PricingPlanVersionEntity> rows = versionRepository.searchPlanVersions(
                tenant.organizationId(), planId, status, pageable);
        return PagedResponse.from(rows.map(this::toVersionSummaryResponse));
    }

    @Transactional(readOnly = true)
    public PricingPlanVersionResponse getVersion(String organizationHeader, UUID planId, UUID versionId) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        PricingPlanVersionEntity versionEntity = versionRepository
                .findByIdAndPricingPlanIdAndOrganizationId(versionId, planId, tenant.organizationId())
                .orElseThrow(() -> new CatalogueException(
                        CatalogueErrorCode.PLAN_VERSION_NOT_FOUND,
                        "Pricing plan version not found."
                ));
        PricingPlanVersionModel model = versionStore.loadPlanVersion(tenant.organizationId(), versionEntity.getId());
        return toVersionResponse(model);
    }

    @Transactional(readOnly = true)
    public PricingValidationResponse validateVersion(String organizationHeader, UUID planId, UUID versionId) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);
        PricingPlanVersionEntity versionEntity = versionRepository
                .findByIdAndPricingPlanIdAndOrganizationId(versionId, planId, tenant.organizationId())
                .orElseThrow(() -> new CatalogueException(
                        CatalogueErrorCode.PLAN_VERSION_NOT_FOUND,
                        "Pricing plan version not found."
                ));
        PricingPlanVersionModel model = versionStore.loadPlanVersion(tenant.organizationId(), versionEntity.getId());
        try {
            configurationValidator.validateVersionConfiguration(model, true);
        } catch (CatalogueException | CurrencyMismatchException ex) {
            metrics.recordInvalidConfiguration();
            throw ex;
        }
        List<String> chargeTypes = model.components().stream()
                .map(c -> ChargeCalculatorRegistry.normalizeKey(c.chargeType()))
                .distinct()
                .toList();
        return new PricingValidationResponse(
                true,
                model.id(),
                model.currency(),
                model.components().size(),
                chargeTypes,
                "Pricing plan version configuration is valid and ready for publication."
        );
    }

    @Transactional
    public PricingPlanVersionResponse publishVersion(
            String organizationHeader,
            UUID planId,
            UUID versionId,
            PublishPlanVersionRequest request,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);
        PricingPlanEntity plan = planRepository.findByIdAndOrganizationId(planId, tenant.organizationId())
                .orElseThrow(() -> new CatalogueException(
                        CatalogueErrorCode.PLAN_NOT_FOUND,
                        "Pricing plan not found."
                ));
        PricingPlanVersionEntity versionEntity = versionRepository
                .findByIdAndPricingPlanIdAndOrganizationId(versionId, planId, tenant.organizationId())
                .orElseThrow(() -> new CatalogueException(
                        CatalogueErrorCode.PLAN_VERSION_NOT_FOUND,
                        "Pricing plan version not found."
                ));

        if (versionEntity.getStatus() != PricingPlanVersionStatus.DRAFT) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_STATE_TRANSITION,
                    "Only DRAFT pricing plan versions can be published (current status: "
                            + versionEntity.getStatus() + ")."
            );
        }

        PricingPlanVersionModel model = versionStore.assembleModel(plan, versionEntity);
        try {
            configurationValidator.validateVersionConfiguration(model, true);
        } catch (CatalogueException | CurrencyMismatchException ex) {
            metrics.recordInvalidConfiguration();
            throw ex;
        }

        Instant now = clockProvider.now();
        Instant effective = request != null && request.effectiveFrom() != null
                ? request.effectiveFrom()
                : versionEntity.getEffectiveFrom();
        versionEntity.markPublished(effective, now);
        versionRepository.save(versionEntity);
        cache.evictAfterCommit(tenant.organizationId(), versionEntity.getId());
        metrics.recordVersionPublished();

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.organizationId(),
                "PRICING_PLAN_VERSION_PUBLISHED",
                "PRICING_PLAN_VERSION",
                versionEntity.getId(),
                Map.of("planId", plan.getId(), "versionNumber", versionEntity.getVersionNumber()),
                clientIp
        ));

        return toVersionResponse(versionStore.assembleModel(plan, versionEntity));
    }

    @Transactional
    public PricingPlanVersionResponse archiveVersion(
            String organizationHeader,
            UUID planId,
            UUID versionId,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);
        PricingPlanEntity plan = planRepository.findByIdAndOrganizationId(planId, tenant.organizationId())
                .orElseThrow(() -> new CatalogueException(
                        CatalogueErrorCode.PLAN_NOT_FOUND,
                        "Pricing plan not found."
                ));
        PricingPlanVersionEntity versionEntity = versionRepository
                .findByIdAndPricingPlanIdAndOrganizationId(versionId, planId, tenant.organizationId())
                .orElseThrow(() -> new CatalogueException(
                        CatalogueErrorCode.PLAN_VERSION_NOT_FOUND,
                        "Pricing plan version not found."
                ));

        if (versionEntity.getStatus() == PricingPlanVersionStatus.ARCHIVED) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_STATE_TRANSITION,
                    "Pricing plan version is already ARCHIVED."
            );
        }

        Instant now = clockProvider.now();
        versionEntity.markArchived(now);
        versionRepository.save(versionEntity);
        cache.evictAfterCommit(tenant.organizationId(), versionEntity.getId());

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.organizationId(),
                "PRICING_PLAN_VERSION_ARCHIVED",
                "PRICING_PLAN_VERSION",
                versionEntity.getId(),
                Map.of("planId", plan.getId(), "versionNumber", versionEntity.getVersionNumber()),
                clientIp
        ));

        return toVersionResponse(versionStore.assembleModel(plan, versionEntity));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PricingPlanResponse> findPlan(UUID organizationId, UUID planId) {
        return planRepository.findByIdAndOrganizationId(planId, organizationId).map(this::toPlanResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PricingPlanVersionResponse> findPlanVersion(UUID organizationId, UUID versionId) {
        return versionRepository.findByIdAndOrganizationId(versionId, organizationId)
                .map(v -> toVersionResponse(versionStore.loadPlanVersion(organizationId, v.getId())));
    }

    private PricingPlanVersionModel buildAndValidateModel(
            PricingPlanEntity plan,
            PricingPlanVersionEntity versionEntity,
            UpsertPlanVersionRequest request
    ) {
        try {
            CurrencyCode planCurrency = plan.getCurrency();
            MinimumCommitmentSpec planCommitment = mapCommitment(
                    request.planMinimumCommitment(), MinimumCommitmentScope.PLAN_LEVEL, planCurrency);

            List<PricingComponentRequest> reqComponents = request.components() == null ? List.of() : request.components();
            List<PricingComponentModel> components = new ArrayList<>(reqComponents.size());

            for (PricingComponentRequest req : reqComponents) {
                AggregationUsageAdapter.MetricReference metricRef = null;
                if (req.metricId() != null || (req.metricCode() != null && !req.metricCode().isBlank())) {
                    metricRef = aggregationUsageAdapter.resolveMetricReference(
                            plan.getOrganizationId(), req.metricId(), req.metricCode());
                }

                ChargeConfigurationRequest cfgReq = req.configuration();
                ChargeConfigurationSpec cfgSpec = new ChargeConfigurationSpec(
                        planCurrency,
                        cfgReq.flatAmount(),
                        cfgReq.unitPrice(),
                        cfgReq.packageSize(),
                        cfgReq.packagePrice(),
                        cfgReq.packageRoundingPolicy(),
                        cfgReq.seatPrice(),
                        cfgReq.isIntegerSeatsOnly(),
                        cfgReq.customConfig()
                );

                List<TierSpec> tiers = req.tiers() == null ? List.of()
                        : req.tiers().stream().map(this::toTierSpec).toList();

                FreeAllowanceSpec allowance = req.freeAllowance() != null
                        ? new FreeAllowanceSpec(
                                req.freeAllowance().allowanceQuantity(),
                                req.freeAllowance().windowGranularity(),
                                req.freeAllowance().isRolloverAllowed())
                        : null;

                MinimumCommitmentSpec compCommitment = mapCommitment(
                        req.minimumCommitment(), MinimumCommitmentScope.COMPONENT_LEVEL, planCurrency);

                components.add(new PricingComponentModel(
                        UuidV7Generator.next(),
                        req.sortOrder(),
                        req.displayName().trim(),
                        req.description() != null ? req.description().trim() : null,
                        ChargeCalculatorRegistry.normalizeKey(req.chargeType()),
                        metricRef != null ? metricRef.metricId() : null,
                        metricRef != null ? metricRef.metricCode() : null,
                        req.isProratable(),
                        req.isTaxable(),
                        cfgSpec,
                        tiers,
                        allowance,
                        compCommitment
                ));
            }

            PricingPlanVersionModel model = new PricingPlanVersionModel(
                    versionEntity.getId(),
                    plan.getId(),
                    plan.getOrganizationId(),
                    plan.getCode(),
                    plan.getName(),
                    versionEntity.getVersionNumber(),
                    versionEntity.getStatus(),
                    request.billingCycle(),
                    planCurrency,
                    request.effectiveFrom(),
                    versionEntity.getPublishedAt(),
                    versionEntity.getArchivedAt(),
                    planCommitment,
                    components
            );

            configurationValidator.validateVersionConfiguration(model, false);
            return model;
        } catch (CatalogueException | CurrencyMismatchException ex) {
            metrics.recordInvalidConfiguration();
            throw ex;
        }
    }

    private MinimumCommitmentSpec mapCommitment(
            MinimumCommitmentRequest req,
            MinimumCommitmentScope scope,
            CurrencyCode planCurrency
    ) {
        if (req == null) {
            return null;
        }
        CurrencyCode commitmentCurrency = req.currency() != null ? req.currency() : planCurrency;
        if (commitmentCurrency != planCurrency) {
            throw new CurrencyMismatchException(planCurrency, commitmentCurrency);
        }
        return new MinimumCommitmentSpec(scope, req.minimumAmount(), commitmentCurrency);
    }

    private TierSpec toTierSpec(TierDefinitionRequest req) {
        return new TierSpec(
                req.tierIndex(),
                req.lowerBound(),
                req.upperBound(),
                req.unitPrice(),
                req.flatFee() != null ? req.flatFee() : BigDecimal.ZERO
        );
    }

    private PricingPlanResponse toPlanResponse(PricingPlanEntity entity) {
        return new PricingPlanResponse(
                entity.getId(),
                entity.getOrganizationId(),
                entity.getCode(),
                entity.getName(),
                entity.getDescription(),
                entity.getCurrency(),
                entity.getStatus(),
                entity.getVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private PricingPlanVersionSummaryResponse toVersionSummaryResponse(PricingPlanVersionEntity entity) {
        return new PricingPlanVersionSummaryResponse(
                entity.getId(),
                entity.getPricingPlanId(),
                entity.getOrganizationId(),
                entity.getVersionNumber(),
                entity.getStatus(),
                entity.getBillingCycle(),
                entity.getCurrency(),
                entity.getEffectiveFrom(),
                entity.getPublishedAt(),
                entity.getArchivedAt(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    public PricingPlanVersionResponse toVersionResponse(PricingPlanVersionModel model) {
        List<PricingComponentResponse> componentResponses = model.components().stream()
                .map(c -> new PricingComponentResponse(
                        c.id(),
                        c.sortOrder(),
                        c.displayName(),
                        c.description(),
                        c.chargeType(),
                        c.metricId(),
                        c.metricCode(),
                        c.proratable(),
                        c.taxable(),
                        c.configuration(),
                        c.tiers(),
                        c.freeAllowance(),
                        c.minimumCommitment()
                ))
                .toList();
        return new PricingPlanVersionResponse(
                model.id(),
                model.pricingPlanId(),
                model.organizationId(),
                model.planCode(),
                model.planName(),
                model.versionNumber(),
                model.status(),
                model.billingCycle(),
                model.currency(),
                model.effectiveFrom(),
                model.publishedAt(),
                model.archivedAt(),
                model.planMinimumCommitment(),
                componentResponses
        );
    }

    private String normalizePlanCode(String rawCode) {
        String normalized = rawCode == null ? "" : rawCode.trim().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                    "Pricing plan code must not be blank."
            );
        }
        return normalized;
    }
}
