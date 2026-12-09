package com.meterflow.credits.application;

import com.meterflow.catalogue.api.CalculatePricingRequest;
import com.meterflow.catalogue.api.PlanCatalogueQueryApi;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingEngineApi;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.credits.api.CreateCreditNoteRequest;
import com.meterflow.credits.api.CreditNoteLineRequest;
import com.meterflow.credits.api.CreditNoteResponse;
import com.meterflow.credits.api.CreditNoteSettlementType;
import com.meterflow.credits.api.CreditNoteStatus;
import com.meterflow.credits.api.EvaluateLateEventAdjustmentRequest;
import com.meterflow.credits.api.LateEventAdjustmentDirection;
import com.meterflow.credits.api.LateEventAdjustmentRecordedEvent;
import com.meterflow.credits.api.LateEventAdjustmentResponse;
import com.meterflow.credits.api.LateEventAdjustmentStatus;
import com.meterflow.credits.api.SettleLateEventAdjustmentRequest;
import com.meterflow.credits.domain.CreditsErrorCode;
import com.meterflow.credits.domain.CreditsException;
import com.meterflow.credits.domain.LateEventDeltaCalculator;
import com.meterflow.credits.infrastructure.persistence.LateEventAdjustmentEntity;
import com.meterflow.credits.infrastructure.persistence.LateEventAdjustmentJpaRepository;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.invoicing.api.InvoiceLineResponse;
import com.meterflow.invoicing.api.InvoiceLineType;
import com.meterflow.invoicing.api.InvoiceQueryApi;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.invoicing.api.InvoiceTraceResponse;
import com.meterflow.metering.api.AggregationWindow;
import com.meterflow.metering.api.MetricCatalogueApi;
import com.meterflow.metering.api.UsageAggregationQueryApi;
import com.meterflow.metering.api.UsageAggregationResponse;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CommandIdempotencyApi;
import com.meterflow.shared.api.OutboxCommand;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.domain.Money;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Computes deterministic, idempotent financial adjustments when late-arriving usage events (within 72h grace)
 * update usage aggregations for periods already covered by FINALIZED historical invoices.
 * Reuses original pricing versions and tax rate snapshots without mutating finalized history.
 */
@Service
public class LateEventAdjustmentService {

    private final InvoiceQueryApi invoiceQueryApi;
    private final PlanCatalogueQueryApi planCatalogueQueryApi;
    private final PricingEngineApi pricingEngineApi;
    private final UsageAggregationQueryApi aggregationQueryApi;
    private final MetricCatalogueApi metricCatalogueApi;
    private final LateEventAdjustmentJpaRepository lateAdjustmentRepository;
    private final CreditNoteService creditNoteService;
    private final LateEventDeltaCalculator deltaCalculator;
    private final CreditsOrganizationContextResolver contextResolver;
    private final CommandIdempotencyApi commandIdempotencyApi;
    private final AuditRecorder auditRecorder;
    private final OutboxWriter outboxWriter;
    private final ApplicationEventPublisher eventPublisher;
    private final ClockProvider clockProvider;
    private final CreditMetrics metrics;
    private final MeterFlowCreditsProperties properties;

    public LateEventAdjustmentService(
            InvoiceQueryApi invoiceQueryApi,
            PlanCatalogueQueryApi planCatalogueQueryApi,
            PricingEngineApi pricingEngineApi,
            UsageAggregationQueryApi aggregationQueryApi,
            MetricCatalogueApi metricCatalogueApi,
            LateEventAdjustmentJpaRepository lateAdjustmentRepository,
            CreditNoteService creditNoteService,
            LateEventDeltaCalculator deltaCalculator,
            CreditsOrganizationContextResolver contextResolver,
            CommandIdempotencyApi commandIdempotencyApi,
            AuditRecorder auditRecorder,
            OutboxWriter outboxWriter,
            ApplicationEventPublisher eventPublisher,
            ClockProvider clockProvider,
            CreditMetrics metrics,
            MeterFlowCreditsProperties properties
    ) {
        this.invoiceQueryApi = invoiceQueryApi;
        this.planCatalogueQueryApi = planCatalogueQueryApi;
        this.pricingEngineApi = pricingEngineApi;
        this.aggregationQueryApi = aggregationQueryApi;
        this.metricCatalogueApi = metricCatalogueApi;
        this.lateAdjustmentRepository = lateAdjustmentRepository;
        this.creditNoteService = creditNoteService;
        this.deltaCalculator = deltaCalculator;
        this.contextResolver = contextResolver;
        this.commandIdempotencyApi = commandIdempotencyApi;
        this.auditRecorder = auditRecorder;
        this.outboxWriter = outboxWriter;
        this.eventPublisher = eventPublisher;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
        this.properties = properties;
    }

    @Transactional
    public LateEventAdjustmentResponse evaluateAdjustment(
            String orgHeader,
            String idempotencyKey,
            EvaluateLateEventAdjustmentRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        if (request == null || (request.invoiceId() == null && request.subscriptionPeriodId() == null)) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_LATE_ADJUSTMENT_OPERATION,
                    "Either invoiceId or subscriptionPeriodId is required."
            );
        }

        UUID targetScope = request.invoiceId() != null ? request.invoiceId() : request.subscriptionPeriodId();
        return commandIdempotencyApi.execute(
                "LATE_ADJ_EVAL:" + targetScope,
                tenant.organizationId(),
                idempotencyKey,
                request,
                201,
                LateEventAdjustmentResponse.class,
                properties.idempotencyTtl(),
                () -> {
                    UUID invoiceId = request.invoiceId();
                    if (invoiceId == null) {
                        invoiceId = invoiceQueryApi
                                .findFinalizedInvoiceForPeriod(tenant.organizationId(), request.subscriptionPeriodId())
                                .map(InvoiceResponse::id)
                                .orElseThrow(() -> new CreditsException(
                                        CreditsErrorCode.INVOICE_NOT_ELIGIBLE_FOR_CREDIT,
                                        "No FINALIZED invoice found for subscription period " + request.subscriptionPeriodId()
                                ));
                    }
                    return evaluateForFinalizedInvoiceInternal(
                            tenant.organizationId(),
                            invoiceId,
                            tenant.actorUserId(),
                            tenant.actorRole(),
                            tenant.actorEmail(),
                            sanitizeKey(idempotencyKey),
                            clientIp
                    );
                }
        ).response();
    }

    @Transactional
    public List<LateEventAdjustmentResponse> detectForCustomerWindow(
            UUID organizationId,
            UUID customerId,
            Instant windowStart,
            Instant windowEnd
    ) {
        List<InvoiceResponse> overlapping = invoiceQueryApi.findFinalizedInvoicesForCustomerInWindow(
                organizationId, customerId, windowStart, windowEnd);
        List<LateEventAdjustmentResponse> results = new ArrayList<>();
        for (InvoiceResponse inv : overlapping) {
            results.add(evaluateForFinalizedInvoiceInternal(
                    organizationId, inv.id(), null, "SYSTEM", "SYSTEM", null, null));
        }
        return results;
    }

    @Transactional
    public LateEventAdjustmentResponse evaluateForFinalizedInvoiceInternal(
            UUID organizationId,
            UUID invoiceId,
            UUID actorUserId,
            String actorRole,
            String actorIdentity,
            String idempotencyKey,
            String clientIp
    ) {
        InvoiceTraceResponse trace = invoiceQueryApi.findInvoiceTrace(organizationId, invoiceId)
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.INVOICE_NOT_ELIGIBLE_FOR_CREDIT,
                        "Invoice not found."
                ));
        InvoiceResponse invoice = trace.invoice();
        if (invoice.status() != InvoiceStatus.FINALIZED) {
            throw new CreditsException(
                    CreditsErrorCode.INVOICE_NOT_ELIGIBLE_FOR_CREDIT,
                    "Late-event financial adjustments apply only to FINALIZED invoices."
            );
        }

        PricingPlanVersionResponse historicalPlanVersion = planCatalogueQueryApi
                .findPlanVersion(organizationId, invoice.pricingPlanVersionId())
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.INVOICE_NOT_ELIGIBLE_FOR_CREDIT,
                        "Historical pricing plan version not found for invoice " + invoice.id()
                ));

        WindowGranularity granularity = trace.pricingCalculationTrace() != null
                ? trace.pricingCalculationTrace().granularity()
                : WindowGranularity.CUSTOM;
        AggregationWindow window = new AggregationWindow(
                granularity, invoice.billingPeriodStart(), invoice.billingPeriodEnd());

        Map<UUID, Long> originalRevisions = new HashMap<>();
        for (InvoiceLineResponse line : trace.lines()) {
            if (line.metricId() != null && line.usageAggregationRevision() != null) {
                originalRevisions.put(line.metricId(), line.usageAggregationRevision());
            }
        }

        Map<UUID, UUID> componentAggIds = new LinkedHashMap<>();
        List<String> sigParts = new ArrayList<>();
        Map<String, Object> revEvidence = new LinkedHashMap<>();
        boolean anyRevisionAdvanced = false;

        List<PricingComponentResponse> metricComponents = historicalPlanVersion.components().stream()
                .filter(c -> c.metricId() != null || (c.metricCode() != null && !c.metricCode().isBlank()))
                .sorted(Comparator.comparing(PricingComponentResponse::id))
                .toList();

        for (PricingComponentResponse comp : metricComponents) {
            UUID metricId = comp.metricId() != null
                    ? comp.metricId()
                    : metricCatalogueApi.findActiveByOrganizationAndCode(organizationId, comp.metricCode())
                            .orElseThrow(() -> new CreditsException(
                                    CreditsErrorCode.INVALID_LATE_ADJUSTMENT_OPERATION,
                                    "Metric '" + comp.metricCode() + "' not found."
                            ))
                            .id();

            UsageAggregationResponse updatedAgg = aggregationQueryApi.recomputeWindow(
                    organizationId, invoice.customerId(), metricId, window);
            componentAggIds.put(comp.id(), updatedAgg.id());

            long origRev = originalRevisions.getOrDefault(metricId, 0L);
            if (updatedAgg.resultRevision() > origRev) {
                anyRevisionAdvanced = true;
            }
            sigParts.add(metricId + ":" + updatedAgg.id() + ":" + updatedAgg.resultRevision());
            revEvidence.put(metricId.toString(), Map.of(
                    "aggregationId", updatedAgg.id().toString(),
                    "originalRevision", origRev,
                    "updatedRevision", updatedAgg.resultRevision(),
                    "updatedValue", updatedAgg.aggregatedValue() != null ? updatedAgg.aggregatedValue() : BigDecimal.ZERO
            ));
        }

        String signature = sigParts.isEmpty() ? "NO_USAGE_COMPONENTS" : String.join("|", sigParts);
        if (signature.length() > 200) {
            signature = Integer.toHexString(signature.hashCode()) + ":" + signature.substring(0, 180);
        }

        Optional<LateEventAdjustmentEntity> existingOpt = lateAdjustmentRepository
                .findByOriginalInvoiceIdAndAggregationRevisionSignature(invoice.id(), signature);
        if (existingOpt.isPresent()) {
            return CreditsMapper.toLateAdjustmentResponse(existingOpt.get());
        }

        Money originalCalcSubtotal = resolveOriginalCalculationSubtotal(trace);
        PricingCalculationTraceResponse recalculated = pricingEngineApi.calculateAndRecord(
                organizationId,
                actorUserId,
                new CalculatePricingRequest(
                        invoice.customerId(),
                        historicalPlanVersion.id(),
                        granularity,
                        invoice.billingPeriodStart(),
                        invoice.billingPeriodEnd(),
                        invoice.currency(),
                        null,
                        componentAggIds
                )
        );
        Money recalculatedSubtotal = Money.of(recalculated.finalTotalAmount(), invoice.currency());
        LateEventDeltaCalculator.LateDeltaResult delta = !anyRevisionAdvanced && recalculatedSubtotal.compareTo(originalCalcSubtotal) == 0
                ? deltaCalculator.computeDelta(invoice.currency(), originalCalcSubtotal, originalCalcSubtotal, trace.taxLines())
                : deltaCalculator.computeDelta(invoice.currency(), originalCalcSubtotal, recalculatedSubtotal, trace.taxLines());

        Instant now = clockProvider.now();
        UUID adjId = UuidV7Generator.next();
        LateEventAdjustmentStatus status = delta.direction() == LateEventAdjustmentDirection.ZERO
                ? LateEventAdjustmentStatus.IGNORED_ZERO
                : LateEventAdjustmentStatus.DETECTED;

        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("planVersionId", historicalPlanVersion.id().toString());
        evidence.put("granularity", granularity.name());
        evidence.put("revisions", revEvidence);

        LateEventAdjustmentEntity entity = new LateEventAdjustmentEntity(
                adjId,
                organizationId,
                invoice.customerId(),
                invoice.subscriptionId(),
                invoice.subscriptionPeriodId(),
                invoice.id(),
                historicalPlanVersion.id(),
                invoice.pricingCalculationId(),
                recalculated.calculationId(),
                signature,
                invoice.currency(),
                originalCalcSubtotal.amount(),
                recalculatedSubtotal.amount(),
                delta.netSubtotalDelta().amount(),
                delta.taxDelta().amount(),
                delta.netTotalDelta().amount(),
                delta.direction(),
                status,
                evidence,
                now,
                idempotencyKey,
                now
        );

        try {
            lateAdjustmentRepository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException ex) {
            return lateAdjustmentRepository
                    .findByOriginalInvoiceIdAndAggregationRevisionSignature(invoice.id(), signature)
                    .map(CreditsMapper::toLateAdjustmentResponse)
                    .orElseThrow(() -> ex);
        }

        eventPublisher.publishEvent(new LateEventAdjustmentRecordedEvent(
                adjId, organizationId, invoice.customerId(), invoice.id(),
                invoice.currency(), delta.direction(),
                delta.netSubtotalDelta().amount(), delta.taxDelta().amount(), delta.netTotalDelta().amount(), now
        ));
        outboxWriter.enqueue(new OutboxCommand(
                "LATE_EVENT_ADJUSTMENT",
                adjId,
                "late_event.adjustment_recorded",
                Map.of(
                        "adjustmentId", adjId.toString(),
                        "originalInvoiceId", invoice.id().toString(),
                        "direction", delta.direction().name(),
                        "netTotalDelta", delta.netTotalDelta().amount(),
                        "currency", invoice.currency().name()
                )
        ));
        auditRecorder.record(new AuditEventCommand(
                actorUserId, actorRole, organizationId,
                "LATE_EVENT_ADJUSTMENT_RECORDED", "LATE_EVENT_ADJUSTMENT", adjId,
                Map.of("invoiceId", invoice.id().toString(), "direction", delta.direction().name(),
                        "netTotalDelta", delta.netTotalDelta().amount().toPlainString()),
                clientIp
        ));
        metrics.recordLateAdjustmentGenerated();

        return CreditsMapper.toLateAdjustmentResponse(entity);
    }

    @Transactional
    public LateEventAdjustmentResponse settleAdjustment(
            String orgHeader,
            UUID adjustmentId,
            String idempotencyKey,
            SettleLateEventAdjustmentRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        SettleLateEventAdjustmentRequest safeReq = request != null
                ? request
                : new SettleLateEventAdjustmentRequest(CreditNoteSettlementType.GRANT_TO_CREDIT_ACCOUNT, true, null);

        return commandIdempotencyApi.execute(
                "LATE_ADJ_SETTLE:" + adjustmentId,
                tenant.organizationId(),
                idempotencyKey,
                safeReq,
                200,
                LateEventAdjustmentResponse.class,
                properties.idempotencyTtl(),
                () -> doSettleAdjustment(tenant, adjustmentId, sanitizeKey(idempotencyKey), safeReq, clientIp)
        ).response();
    }

    private LateEventAdjustmentResponse doSettleAdjustment(
            CreditsOrganizationContextResolver.AuthorizedTenant tenant,
            UUID adjustmentId,
            String idempotencyKey,
            SettleLateEventAdjustmentRequest request,
            String clientIp
    ) {
        LateEventAdjustmentEntity adj = lateAdjustmentRepository
                .findByIdAndOrganizationIdForUpdate(adjustmentId, tenant.organizationId())
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.LATE_ADJUSTMENT_NOT_FOUND,
                        "Late-event adjustment not found."
                ));

        if (adj.getAdjustmentDirection() == LateEventAdjustmentDirection.ZERO
                || adj.getStatus() == LateEventAdjustmentStatus.IGNORED_ZERO) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_LATE_ADJUSTMENT_OPERATION,
                    "Zero-delta late-event adjustment does not require financial settlement."
            );
        }
        if (adj.getStatus() == LateEventAdjustmentStatus.APPLIED_TO_CREDIT_NOTE
                || adj.getStatus() == LateEventAdjustmentStatus.SETTLED) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_LATE_ADJUSTMENT_OPERATION,
                    "Late-event adjustment is already settled (status=" + adj.getStatus() + ")."
            );
        }

        Instant now = clockProvider.now();
        if (adj.getAdjustmentDirection() == LateEventAdjustmentDirection.CREDIT) {
            BigDecimal creditSub = adj.getNetSubtotalDelta().abs();
            BigDecimal creditTax = adj.getTaxDelta().abs();
            CreditNoteSettlementType settlementType = request.settlementType() != null
                    ? request.settlementType()
                    : CreditNoteSettlementType.GRANT_TO_CREDIT_ACCOUNT;
            String reason = request.reason() != null && !request.reason().isBlank()
                    ? request.reason().trim()
                    : "Late usage credit adjustment " + adj.getId();

            CreditNoteResponse cn = creditNoteService.createCreditNoteInternal(
                    tenant.organizationId(),
                    adj.getOriginalInvoiceId(),
                    null,
                    request.isAutoFinalizeCreditNote() ? CreditNoteStatus.APPROVED : CreditNoteStatus.DRAFT,
                    new CreateCreditNoteRequest(
                            settlementType,
                            reason,
                            List.of(new CreditNoteLineRequest(null, reason, null, creditSub, creditTax, false)),
                            false
                    ),
                    tenant.actorUserId(),
                    tenant.actorRole(),
                    tenant.actorEmail(),
                    idempotencyKey != null ? "LA_CN:" + idempotencyKey : null,
                    clientIp
            );
            if (request.isAutoFinalizeCreditNote()) {
                cn = creditNoteService.finalizeCreditNoteInternal(
                        tenant.organizationId(), cn.id(),
                        tenant.actorUserId(), tenant.actorRole(), tenant.actorEmail(), clientIp
                );
            }
            adj.markAppliedToCreditNote(cn.id(), now);
        } else {
            LateEventAdjustmentStatus targetStatus = adj.getStatus() == LateEventAdjustmentStatus.DETECTED
                    ? LateEventAdjustmentStatus.QUEUED_FOR_NEXT_INVOICE
                    : LateEventAdjustmentStatus.SETTLED;
            adj.markQueuedOrSettled(targetStatus, now);
        }

        lateAdjustmentRepository.saveAndFlush(adj);
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "LATE_EVENT_ADJUSTMENT_SETTLED", "LATE_EVENT_ADJUSTMENT", adj.getId(),
                Map.of("status", adj.getStatus().name()), clientIp));
        return CreditsMapper.toLateAdjustmentResponse(adj);
    }

    @Transactional(readOnly = true)
    public PagedResponse<LateEventAdjustmentResponse> listAdjustments(
            String orgHeader,
            UUID customerId,
            UUID invoiceId,
            LateEventAdjustmentStatus status,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<LateEventAdjustmentEntity> rows = lateAdjustmentRepository.searchLateAdjustments(
                tenant.organizationId(), customerId, invoiceId, status, pageable);
        return PagedResponse.from(rows.map(CreditsMapper::toLateAdjustmentResponse));
    }

    private Money resolveOriginalCalculationSubtotal(InvoiceTraceResponse trace) {
        if (trace.pricingCalculationTrace() != null && trace.pricingCalculationTrace().finalTotalAmount() != null) {
            return Money.of(trace.pricingCalculationTrace().finalTotalAmount(), trace.invoice().currency());
        }
        Money sum = Money.zero(trace.invoice().currency());
        for (InvoiceLineResponse l : trace.lines()) {
            if (l.lineType() != InvoiceLineType.PRORATION_ADJUSTMENT) {
                sum = sum.add(Money.of(l.netAmount(), trace.invoice().currency()));
            }
        }
        return sum;
    }

    private String sanitizeKey(String idempotencyKey) {
        return (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey.trim();
    }
}
