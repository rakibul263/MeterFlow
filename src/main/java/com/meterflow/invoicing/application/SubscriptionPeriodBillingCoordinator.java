package com.meterflow.invoicing.application;

import com.meterflow.catalogue.api.CalculatePricingRequest;
import com.meterflow.catalogue.api.PlanCatalogueQueryApi;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingEngineApi;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.invoicing.api.InvoiceHistoryEventType;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.invoicing.domain.InvoiceDraft;
import com.meterflow.invoicing.domain.InvoiceDraftCalculator;
import com.meterflow.invoicing.domain.InvoiceLineDraft;
import com.meterflow.invoicing.domain.InvoiceStateMachine;
import com.meterflow.invoicing.domain.InvoiceTaxLineSpec;
import com.meterflow.invoicing.domain.InvoicingErrorCode;
import com.meterflow.invoicing.domain.InvoicingException;
import com.meterflow.invoicing.domain.TaxRuleSpec;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceLineEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceLineJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceProrationConsumptionEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceProrationConsumptionJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceTaxLineEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceTaxLineJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.TaxRuleJpaRepository;
import com.meterflow.metering.api.AggregationWindow;
import com.meterflow.metering.api.MetricCatalogueApi;
import com.meterflow.metering.api.UsageAggregationQueryApi;
import com.meterflow.metering.api.UsageAggregationResponse;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.subscription.api.BillableSubscriptionPeriod;
import com.meterflow.subscription.api.ProrationAdjustmentResponse;
import com.meterflow.subscription.api.SubscriptionPeriodStatus;
import com.meterflow.subscription.api.SubscriptionQueryApi;
import com.meterflow.subscription.api.SubscriptionStatus;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Executes billing for a single staged subscription period inside the caller's chunk transaction:
 * ensures Phase 4 aggregations, invokes Phase 5 {@link PricingEngineApi}, attaches unconsumed
 * Phase 6 prorations, applies effective-dated Phase 7 tax rules, persists idempotent drafts,
 * and optionally finalizes atomically.
 */
@Service
public class SubscriptionPeriodBillingCoordinator {

    private final SubscriptionQueryApi subscriptionQueryApi;
    private final PlanCatalogueQueryApi planCatalogueQueryApi;
    private final PricingEngineApi pricingEngineApi;
    private final UsageAggregationQueryApi aggregationQueryApi;
    private final MetricCatalogueApi metricCatalogueApi;
    private final TaxRuleJpaRepository taxRuleRepository;
    private final InvoiceJpaRepository invoiceRepository;
    private final InvoiceLineJpaRepository lineRepository;
    private final InvoiceTaxLineJpaRepository taxLineRepository;
    private final InvoiceProrationConsumptionJpaRepository prorationConsumptionRepository;
    private final InvoiceDraftCalculator draftCalculator;
    private final InvoiceStateMachine stateMachine;
    private final InvoiceFinalizer invoiceFinalizer;
    private final InvoiceHistoryRecorder historyRecorder;
    private final ClockProvider clockProvider;
    private final BillingMetrics metrics;

    public SubscriptionPeriodBillingCoordinator(
            SubscriptionQueryApi subscriptionQueryApi,
            PlanCatalogueQueryApi planCatalogueQueryApi,
            PricingEngineApi pricingEngineApi,
            UsageAggregationQueryApi aggregationQueryApi,
            MetricCatalogueApi metricCatalogueApi,
            TaxRuleJpaRepository taxRuleRepository,
            InvoiceJpaRepository invoiceRepository,
            InvoiceLineJpaRepository lineRepository,
            InvoiceTaxLineJpaRepository taxLineRepository,
            InvoiceProrationConsumptionJpaRepository prorationConsumptionRepository,
            InvoiceDraftCalculator draftCalculator,
            InvoiceStateMachine stateMachine,
            InvoiceFinalizer invoiceFinalizer,
            InvoiceHistoryRecorder historyRecorder,
            ClockProvider clockProvider,
            BillingMetrics metrics
    ) {
        this.subscriptionQueryApi = subscriptionQueryApi;
        this.planCatalogueQueryApi = planCatalogueQueryApi;
        this.pricingEngineApi = pricingEngineApi;
        this.aggregationQueryApi = aggregationQueryApi;
        this.metricCatalogueApi = metricCatalogueApi;
        this.taxRuleRepository = taxRuleRepository;
        this.invoiceRepository = invoiceRepository;
        this.lineRepository = lineRepository;
        this.taxLineRepository = taxLineRepository;
        this.prorationConsumptionRepository = prorationConsumptionRepository;
        this.draftCalculator = draftCalculator;
        this.stateMachine = stateMachine;
        this.invoiceFinalizer = invoiceFinalizer;
        this.historyRecorder = historyRecorder;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public BillingOutcome processBillingItem(
            BillingRunItemEntity item,
            boolean autoFinalize,
            UUID actorUserId,
            String actorIdentity
    ) {
        Timer.Sample sample = metrics.startSample();
        try {
            UUID orgId = item.getOrganizationId();
            UUID subId = item.getSubscriptionId();
            UUID periodId = item.getSubscriptionPeriodId();

            Optional<InvoiceEntity> existingOpt = invoiceRepository.findActiveForPeriod(subId, periodId);
            if (existingOpt.isPresent() && existingOpt.get().getStatus() == InvoiceStatus.FINALIZED) {
                InvoiceEntity finalized = existingOpt.get();
                return new BillingOutcome(finalized.getId(), false, false);
            }

            var sub = subscriptionQueryApi.findSubscription(orgId, subId)
                    .orElseThrow(() -> new InvoicingException(
                            InvoicingErrorCode.ELIGIBILITY_ERROR,
                            "Subscription not found for billing item " + item.getId()
                    ));
            var period = subscriptionQueryApi.findPeriod(orgId, periodId)
                    .orElseThrow(() -> new InvoicingException(
                            InvoicingErrorCode.ELIGIBILITY_ERROR,
                            "Subscription period not found for billing item " + item.getId()
                    ));

            if (period.trial()) {
                throw new InvoicingException(
                        InvoicingErrorCode.ELIGIBILITY_ERROR,
                        "Unconverted trial periods are not billable."
                );
            }
            if (sub.status() == SubscriptionStatus.PENDING
                    || sub.status() == SubscriptionStatus.TRIALING
                    || sub.status() == SubscriptionStatus.EXPIRED) {
                throw new InvoicingException(
                        InvoicingErrorCode.ELIGIBILITY_ERROR,
                        "Subscription in state " + sub.status() + " is not billable."
                );
            }

            BillableSubscriptionPeriod billablePeriod = new BillableSubscriptionPeriod(
                    period.id(),
                    orgId,
                    sub.customerId(),
                    sub.id(),
                    sub.pricingPlanId(),
                    period.pricingPlanVersionId(),
                    sub.currency(),
                    sub.billingCycle(),
                    sub.status(),
                    period.status(),
                    sub.seatCount(),
                    sub.usageEligible(),
                    period.periodIndex(),
                    period.periodStart(),
                    period.periodEnd(),
                    period.graceEndsAt(),
                    sub.cancelledAt(),
                    sub.pausedAt(),
                    period.closedAt()
            );

            PricingPlanVersionResponse planVersion = planCatalogueQueryApi
                    .findPlanVersion(orgId, period.pricingPlanVersionId())
                    .orElseThrow(() -> new InvoicingException(
                            InvoicingErrorCode.ELIGIBILITY_ERROR,
                            "Pinned pricing plan version not found in organization."
                    ));
            if (planVersion.status() != PricingPlanVersionStatus.PUBLISHED
                    && planVersion.status() != PricingPlanVersionStatus.ARCHIVED) {
                throw new InvoicingException(
                        InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                        "Pinned plan version cannot be in DRAFT state during billing."
                );
            }

            Instant effectiveEnd = billablePeriod.effectivePeriodEnd();
            PricingCalculationTraceResponse pricingTrace = computePlanPricing(
                    orgId, sub.customerId(), planVersion, billablePeriod.periodStart(), effectiveEnd, actorUserId);

            // Exclude prorations already locked by any other invoice (keeping prorations currently attached to THIS draft if recalculating)
            UUID draftId = existingOpt.map(InvoiceEntity::getId).orElseGet(UuidV7Generator::next);
            List<ProrationAdjustmentResponse> windowProrations = subscriptionQueryApi.findProrationAdjustmentsInWindow(
                    orgId, sub.id(), billablePeriod.periodStart(), effectiveEnd);
            Set<UUID> alreadyConsumedElsewhere = new HashSet<>();
            for (InvoiceProrationConsumptionEntity c : prorationConsumptionRepository.findAllById(
                    windowProrations.stream().map(ProrationAdjustmentResponse::id).toList())) {
                if (!c.getInvoiceId().equals(draftId)) {
                    alreadyConsumedElsewhere.add(c.getProrationAdjustmentId());
                }
            }
            List<ProrationAdjustmentResponse> availableProrations = windowProrations.stream()
                    .filter(p -> !alreadyConsumedElsewhere.contains(p.id()))
                    .toList();

            List<TaxRuleSpec> activeTaxRules;
            try {
                activeTaxRules = taxRuleRepository.findActiveEffectiveAt(orgId, effectiveEnd).stream()
                        .map(InvoicingMapper::toTaxRuleSpec)
                        .toList();
            } catch (RuntimeException ex) {
                metrics.recordTaxFailure();
                throw ex;
            }

            Instant now = clockProvider.now();
            InvoiceDraft draft;
            try {
                draft = draftCalculator.calculateDraft(
                        draftId,
                        item.getBillingRunId(),
                        billablePeriod,
                        planVersion,
                        pricingTrace,
                        availableProrations,
                        activeTaxRules,
                        now
                );
            } catch (InvoicingException ex) {
                if (ex.getErrorCode() == InvoicingErrorCode.INVALID_TAX_CONFIGURATION) {
                    metrics.recordTaxFailure();
                }
                throw ex;
            }

            boolean createdDraft = existingOpt.isEmpty();
            InvoiceEntity invoiceEntity;
            if (createdDraft) {
                invoiceEntity = new InvoiceEntity(
                        draft.getInvoiceId(),
                        draft.getOrganizationId(),
                        draft.getCustomerId(),
                        draft.getSubscriptionId(),
                        draft.getSubscriptionPeriodId(),
                        draft.getBillingRunId(),
                        draft.getPricingPlanId(),
                        draft.getPricingPlanVersionId(),
                        draft.getPricingCalculationId(),
                        draft.getCurrency(),
                        draft.getBillingPeriod().startInclusive(),
                        draft.getBillingPeriod().endExclusive(),
                        draft.getTotals().subtotal().amount(),
                        draft.getTotals().discountTotal().amount(),
                        draft.getTotals().taxTotal().amount(),
                        draft.getTotals().grandTotal().amount(),
                        draft.getCalculationTrace().get("roundingMode").toString(),
                        draft.getCalculationTrace(),
                        now
                );
                invoiceRepository.saveAndFlush(invoiceEntity);
            } else {
                invoiceEntity = existingOpt.get();
                stateMachine.assertRecalculatable(invoiceEntity.getStatus());
                invoiceEntity.recalculateDraft(
                        draft.getBillingRunId(),
                        draft.getPricingPlanVersionId(),
                        draft.getPricingCalculationId(),
                        draft.getTotals().subtotal().amount(),
                        draft.getTotals().discountTotal().amount(),
                        draft.getTotals().taxTotal().amount(),
                        draft.getTotals().grandTotal().amount(),
                        draft.getCalculationTrace(),
                        now
                );
                invoiceRepository.saveAndFlush(invoiceEntity);
                lineRepository.deleteByInvoiceId(invoiceEntity.getId());
                taxLineRepository.deleteByInvoiceId(invoiceEntity.getId());
                prorationConsumptionRepository.deleteByInvoiceId(invoiceEntity.getId());
                lineRepository.flush();
                taxLineRepository.flush();
                prorationConsumptionRepository.flush();
            }

            for (InvoiceLineDraft line : draft.getLines()) {
                lineRepository.save(new InvoiceLineEntity(
                        line.id(),
                        invoiceEntity.getId(),
                        invoiceEntity.getOrganizationId(),
                        line.lineNumber(),
                        line.lineType(),
                        line.description(),
                        line.metricId(),
                        line.metricCode(),
                        line.pricingComponentId(),
                        line.pricingPlanVersionId(),
                        line.pricingCalculationId(),
                        line.pricingCalculationLineId(),
                        line.usageAggregationId(),
                        line.usageAggregationRevision(),
                        line.prorationAdjustmentId(),
                        line.quantity(),
                        line.freeAllowanceDeducted(),
                        line.billableQuantity(),
                        line.unitPrice(),
                        line.grossAmount().amount(),
                        line.taxable(),
                        line.taxAmount().amount(),
                        line.netAmount().amount(),
                        invoiceEntity.getCurrency(),
                        line.calculationMetadata(),
                        now
                ));
            }

            for (InvoiceTaxLineSpec tl : draft.getTaxLines()) {
                taxLineRepository.save(new InvoiceTaxLineEntity(
                        tl.id(),
                        invoiceEntity.getId(),
                        invoiceEntity.getOrganizationId(),
                        tl.taxRuleId(),
                        tl.taxRuleCodeSnapshot(),
                        tl.taxNameSnapshot(),
                        tl.taxTypeSnapshot(),
                        tl.ratePercentSnapshot(),
                        tl.calculationModeSnapshot(),
                        tl.applicableCategory(),
                        tl.taxableBasisAmount().amount(),
                        tl.taxAmount().amount(),
                        invoiceEntity.getCurrency(),
                        tl.effectiveAtUsed(),
                        now
                ));
            }

            for (UUID prorationId : draft.getConsumedProrationIds()) {
                prorationConsumptionRepository.save(new InvoiceProrationConsumptionEntity(
                        prorationId,
                        invoiceEntity.getOrganizationId(),
                        invoiceEntity.getId(),
                        invoiceEntity.getSubscriptionId(),
                        now
                ));
            }

            Map<String, Object> histMeta = new LinkedHashMap<>();
            histMeta.put("billingRunId", item.getBillingRunId().toString());
            histMeta.put("grandTotalAmount", invoiceEntity.getGrandTotalAmount());
            historyRecorder.record(
                    invoiceEntity.getOrganizationId(),
                    invoiceEntity.getId(),
                    createdDraft ? InvoiceHistoryEventType.DRAFT_CREATED : InvoiceHistoryEventType.DRAFT_RECALCULATED,
                    createdDraft ? null : InvoiceStatus.DRAFT,
                    InvoiceStatus.DRAFT,
                    actorUserId,
                    actorIdentity,
                    createdDraft ? "Draft invoice generated by billing run" : "Draft invoice recalculated",
                    histMeta
            );

            metrics.recordDraftCreated();
            boolean finalizedNow = false;
            if (autoFinalize) {
                invoiceFinalizer.finalizeDraftInvoice(
                        invoiceEntity, actorUserId, actorIdentity, null, null,
                        "Auto-finalized by billing run " + item.getBillingRunId());
                finalizedNow = true;
            }
            metrics.recordSubscriptionProcessed();
            return new BillingOutcome(invoiceEntity.getId(), createdDraft, finalizedNow);
        } finally {
            metrics.stopInvoiceTimer(sample);
        }
    }

    private PricingCalculationTraceResponse computePlanPricing(
            UUID orgId,
            UUID customerId,
            PricingPlanVersionResponse planVersion,
            Instant windowStart,
            Instant windowEnd,
            UUID actorUserId
    ) {
        List<PricingComponentResponse> metricComponents = planVersion.components().stream()
                .filter(c -> c.metricId() != null || (c.metricCode() != null && !c.metricCode().isBlank()))
                .toList();

        boolean allMonthlyAllowancesCompatible = planVersion.components().stream()
                .allMatch(c -> c.freeAllowance() == null || c.freeAllowance().windowGranularity() == WindowGranularity.MONTHLY);

        Map<UUID, UUID> componentAggIds = new HashMap<>();
        WindowGranularity selectedGranularity = WindowGranularity.CUSTOM;

        if (allMonthlyAllowancesCompatible && !metricComponents.isEmpty()) {
            boolean allMonthlyPresent = true;
            Map<UUID, UUID> monthlyCandidate = new HashMap<>();
            for (PricingComponentResponse c : metricComponents) {
                UUID metricId = resolveMetricId(orgId, c);
                Optional<UsageAggregationResponse> agg = aggregationQueryApi.findAggregation(
                        orgId, customerId, metricId, WindowGranularity.MONTHLY, windowStart, windowEnd);
                if (agg.isEmpty()) {
                    allMonthlyPresent = false;
                    break;
                }
                monthlyCandidate.put(c.id(), agg.get().id());
            }
            if (allMonthlyPresent) {
                selectedGranularity = WindowGranularity.MONTHLY;
                componentAggIds.putAll(monthlyCandidate);
            }
        }

        if (selectedGranularity == WindowGranularity.CUSTOM) {
            AggregationWindow customWindow = AggregationWindow.custom(windowStart, windowEnd);
            for (PricingComponentResponse c : metricComponents) {
                UUID metricId = resolveMetricId(orgId, c);
                UsageAggregationResponse agg = aggregationQueryApi
                        .findAggregation(orgId, customerId, metricId, WindowGranularity.CUSTOM, windowStart, windowEnd)
                        .orElseGet(() -> aggregationQueryApi.recomputeWindow(orgId, customerId, metricId, customWindow));
                componentAggIds.put(c.id(), agg.id());
            }
        }

        CalculatePricingRequest calcRequest = new CalculatePricingRequest(
                customerId,
                planVersion.id(),
                selectedGranularity,
                windowStart,
                windowEnd,
                planVersion.currency(),
                null,
                componentAggIds
        );
        return pricingEngineApi.calculateAndRecord(orgId, actorUserId, calcRequest);
    }

    private UUID resolveMetricId(UUID orgId, PricingComponentResponse component) {
        if (component.metricId() != null) {
            return component.metricId();
        }
        return metricCatalogueApi.findActiveByOrganizationAndCode(orgId, component.metricCode())
                .orElseThrow(() -> new InvoicingException(
                        InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                        "Referenced billable metric '" + component.metricCode() + "' not found."
                ))
                .id();
    }

    public record BillingOutcome(UUID invoiceId, boolean draftCreated, boolean finalizedNow) {
    }
}
