package com.meterflow.credits.application;

import com.meterflow.credits.api.CorrectionApprovalDecision;
import com.meterflow.credits.api.CorrectionRequestResponse;
import com.meterflow.credits.api.CorrectionRequestStatus;
import com.meterflow.credits.api.CreateCorrectionRequest;
import com.meterflow.credits.api.CreateCreditNoteRequest;
import com.meterflow.credits.api.CreateDisputeRequest;
import com.meterflow.credits.api.CreditNoteLineRequest;
import com.meterflow.credits.api.CreditNoteResponse;
import com.meterflow.credits.api.CreditNoteStatus;
import com.meterflow.credits.api.DecisionCorrectionRequest;
import com.meterflow.credits.api.DisputeHistoryResponse;
import com.meterflow.credits.api.DisputeOperation;
import com.meterflow.credits.api.DisputeResolvedEvent;
import com.meterflow.credits.api.DisputeResponse;
import com.meterflow.credits.api.DisputeStatus;
import com.meterflow.credits.api.ResolveDisputeRequest;
import com.meterflow.credits.api.RespondDisputeRequest;
import com.meterflow.credits.api.ReviewDisputeRequest;
import com.meterflow.credits.domain.CreditNoteCalculator;
import com.meterflow.credits.domain.CreditsErrorCode;
import com.meterflow.credits.domain.CreditsException;
import com.meterflow.credits.domain.DisputeStateMachine;
import com.meterflow.credits.infrastructure.persistence.CorrectionApprovalEntity;
import com.meterflow.credits.infrastructure.persistence.CorrectionApprovalJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CorrectionRequestEntity;
import com.meterflow.credits.infrastructure.persistence.CorrectionRequestJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditNoteJpaRepository;
import com.meterflow.credits.infrastructure.persistence.DisputeEntity;
import com.meterflow.credits.infrastructure.persistence.DisputeHistoryEntity;
import com.meterflow.credits.infrastructure.persistence.DisputeHistoryJpaRepository;
import com.meterflow.credits.infrastructure.persistence.DisputeJpaRepository;
import com.meterflow.credits.infrastructure.persistence.InvoiceCreditSummaryEntity;
import com.meterflow.credits.infrastructure.persistence.InvoiceCreditSummaryJpaRepository;
import com.meterflow.credits.infrastructure.persistence.JdbcCreditsLockHelper;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.invoicing.api.InvoiceLineResponse;
import com.meterflow.invoicing.api.InvoiceQueryApi;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.invoicing.api.InvoiceTraceResponse;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Orchestrates auditable customer billing disputes, multi-step correction request approvals,
 * active-line concurrency exclusion, and execution into finalized Credit Notes.
 */
@Service
public class DisputeAndCorrectionService {

    private final InvoiceQueryApi invoiceQueryApi;
    private final DisputeJpaRepository disputeRepository;
    private final DisputeHistoryJpaRepository disputeHistoryRepository;
    private final CorrectionRequestJpaRepository correctionRepository;
    private final CorrectionApprovalJpaRepository approvalRepository;
    private final InvoiceCreditSummaryJpaRepository summaryRepository;
    private final CreditNoteJpaRepository creditNoteRepository;
    private final CreditNoteService creditNoteService;
    private final JdbcCreditsLockHelper lockHelper;
    private final CreditNoteCalculator creditNoteCalculator;
    private final DisputeStateMachine disputeStateMachine;
    private final CreditsOrganizationContextResolver contextResolver;
    private final CommandIdempotencyApi commandIdempotencyApi;
    private final AuditRecorder auditRecorder;
    private final OutboxWriter outboxWriter;
    private final ApplicationEventPublisher eventPublisher;
    private final ClockProvider clockProvider;
    private final CreditMetrics metrics;
    private final MeterFlowCreditsProperties properties;

    public DisputeAndCorrectionService(
            InvoiceQueryApi invoiceQueryApi,
            DisputeJpaRepository disputeRepository,
            DisputeHistoryJpaRepository disputeHistoryRepository,
            CorrectionRequestJpaRepository correctionRepository,
            CorrectionApprovalJpaRepository approvalRepository,
            InvoiceCreditSummaryJpaRepository summaryRepository,
            CreditNoteJpaRepository creditNoteRepository,
            CreditNoteService creditNoteService,
            JdbcCreditsLockHelper lockHelper,
            CreditNoteCalculator creditNoteCalculator,
            DisputeStateMachine disputeStateMachine,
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
        this.disputeRepository = disputeRepository;
        this.disputeHistoryRepository = disputeHistoryRepository;
        this.correctionRepository = correctionRepository;
        this.approvalRepository = approvalRepository;
        this.summaryRepository = summaryRepository;
        this.creditNoteRepository = creditNoteRepository;
        this.creditNoteService = creditNoteService;
        this.lockHelper = lockHelper;
        this.creditNoteCalculator = creditNoteCalculator;
        this.disputeStateMachine = disputeStateMachine;
        this.contextResolver = contextResolver;
        this.commandIdempotencyApi = commandIdempotencyApi;
        this.auditRecorder = auditRecorder;
        this.outboxWriter = outboxWriter;
        this.eventPublisher = eventPublisher;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
        this.properties = properties;
    }

    // -------------------------------------------------------------------------
    // Disputes
    // -------------------------------------------------------------------------

    @Transactional
    public DisputeResponse openDispute(
            String orgHeader,
            UUID invoiceId,
            String idempotencyKey,
            CreateDisputeRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        return commandIdempotencyApi.execute(
                "DISPUTE_OPEN:" + invoiceId,
                tenant.organizationId(),
                idempotencyKey,
                request,
                201,
                DisputeResponse.class,
                properties.idempotencyTtl(),
                () -> {
                    InvoiceTraceResponse trace = invoiceQueryApi.findInvoiceTrace(tenant.organizationId(), invoiceId)
                            .orElseThrow(() -> new CreditsException(
                                    CreditsErrorCode.INVOICE_NOT_ELIGIBLE_FOR_CREDIT,
                                    "Invoice not found."
                            ));
                    var invoice = trace.invoice();
                    if (invoice.status() != InvoiceStatus.FINALIZED) {
                        throw new CreditsException(
                                CreditsErrorCode.INVOICE_NOT_ELIGIBLE_FOR_CREDIT,
                                "Disputes can only be opened on FINALIZED invoices."
                        );
                    }
                    if (request.invoiceLineId() != null && trace.lines().stream()
                            .noneMatch(l -> l.id().equals(request.invoiceLineId()))) {
                        throw new CreditsException(
                                CreditsErrorCode.INVALID_CREDIT_NOTE_LINES,
                                "Referenced invoice line does not belong to invoice " + invoiceId
                        );
                    }

                    Instant now = clockProvider.now();
                    UUID disputeId = UuidV7Generator.next();
                    DisputeEntity entity = new DisputeEntity(
                            disputeId,
                            tenant.organizationId(),
                            invoice.customerId(),
                            invoice.id(),
                            request.invoiceLineId(),
                            request.category(),
                            request.explanation().trim(),
                            tenant.actorUserId(),
                            tenant.actorEmail(),
                            sanitizeKey(idempotencyKey),
                            now
                    );
                    disputeRepository.saveAndFlush(entity);
                    recordDisputeHistory(tenant.organizationId(), disputeId, "DISPUTE_OPENED",
                            null, DisputeStatus.OPEN, tenant.actorUserId(), tenant.actorEmail(),
                            request.explanation().trim(), Map.of("category", request.category().name()), now);
                    auditRecorder.record(new AuditEventCommand(
                            tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                            "DISPUTE_OPENED", "DISPUTE", disputeId,
                            Map.of("invoiceId", invoice.id().toString(), "category", request.category().name()),
                            clientIp
                    ));
                    metrics.recordDisputeOpened();
                    return CreditsMapper.toDisputeResponse(entity);
                }
        ).response();
    }

    @Transactional(readOnly = true)
    public PagedResponse<DisputeResponse> listDisputes(
            String orgHeader,
            UUID customerId,
            UUID invoiceId,
            DisputeStatus status,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<DisputeEntity> rows = disputeRepository.searchDisputes(
                tenant.organizationId(), customerId, invoiceId, status, pageable);
        return PagedResponse.from(rows.map(CreditsMapper::toDisputeResponse));
    }

    @Transactional(readOnly = true)
    public DisputeResponse getDispute(String orgHeader, UUID disputeId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        return CreditsMapper.toDisputeResponse(requireDispute(disputeId, tenant.organizationId()));
    }

    @Transactional(readOnly = true)
    public PagedResponse<DisputeHistoryResponse> getDisputeHistory(String orgHeader, UUID disputeId, int page, int size) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        requireDispute(disputeId, tenant.organizationId());
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        return PagedResponse.from(disputeHistoryRepository
                .findByDisputeIdAndOrganizationIdOrderByCreatedAtDescIdDesc(disputeId, tenant.organizationId(), pageable)
                .map(CreditsMapper::toDisputeHistoryResponse));
    }

    @Transactional
    public DisputeResponse reviewDispute(String orgHeader, UUID disputeId, ReviewDisputeRequest request, String clientIp) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        DisputeEntity d = requireDisputeForUpdate(disputeId, tenant.organizationId());
        var prev = d.getStatus();
        disputeStateMachine.validateTransition(prev, DisputeOperation.START_REVIEW);

        Instant now = clockProvider.now();
        UUID reviewerId = request != null && request.assignedReviewerUserId() != null
                ? request.assignedReviewerUserId() : tenant.actorUserId();
        String reviewerIdentity = request != null && request.reviewerIdentity() != null && !request.reviewerIdentity().isBlank()
                ? request.reviewerIdentity().trim() : tenant.actorEmail();
        String notes = request != null ? request.notes() : null;

        d.moveToReview(reviewerId, reviewerIdentity, notes, now);
        disputeRepository.saveAndFlush(d);
        recordDisputeHistory(tenant.organizationId(), d.getId(), "DISPUTE_UNDER_REVIEW",
                prev, DisputeStatus.UNDER_REVIEW, tenant.actorUserId(), tenant.actorEmail(),
                notes, Map.of("assignedReviewer", reviewerIdentity), now);
        return CreditsMapper.toDisputeResponse(d);
    }

    @Transactional
    public DisputeResponse requestInfoOnDispute(String orgHeader, UUID disputeId, RespondDisputeRequest request) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        DisputeEntity d = requireDisputeForUpdate(disputeId, tenant.organizationId());
        var prev = d.getStatus();
        disputeStateMachine.validateTransition(prev, DisputeOperation.REQUEST_INFO);
        Instant now = clockProvider.now();
        d.requestInformation(request.message().trim(), now);
        disputeRepository.saveAndFlush(d);
        recordDisputeHistory(tenant.organizationId(), d.getId(), "DISPUTE_INFO_REQUESTED",
                prev, DisputeStatus.NEEDS_INFORMATION, tenant.actorUserId(), tenant.actorEmail(),
                request.message().trim(), Map.of(), now);
        return CreditsMapper.toDisputeResponse(d);
    }

    @Transactional
    public DisputeResponse respondToDispute(String orgHeader, UUID disputeId, RespondDisputeRequest request) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        DisputeEntity d = requireDisputeForUpdate(disputeId, tenant.organizationId());
        var prev = d.getStatus();
        disputeStateMachine.validateTransition(prev, DisputeOperation.SUBMIT_INFO);
        Instant now = clockProvider.now();
        d.respondWithInfo(request.message().trim(), now);
        disputeRepository.saveAndFlush(d);
        recordDisputeHistory(tenant.organizationId(), d.getId(), "DISPUTE_CUSTOMER_RESPONDED",
                prev, DisputeStatus.UNDER_REVIEW, tenant.actorUserId(), tenant.actorEmail(),
                request.message().trim(), Map.of(), now);
        return CreditsMapper.toDisputeResponse(d);
    }

    @Transactional
    public DisputeResponse resolveDispute(String orgHeader, UUID disputeId, ResolveDisputeRequest request, String clientIp) {
        return resolveOrRejectDispute(orgHeader, disputeId, DisputeOperation.RESOLVE, request, clientIp);
    }

    @Transactional
    public DisputeResponse rejectDispute(String orgHeader, UUID disputeId, ResolveDisputeRequest request, String clientIp) {
        return resolveOrRejectDispute(orgHeader, disputeId, DisputeOperation.REJECT, request, clientIp);
    }

    private DisputeResponse resolveOrRejectDispute(
            String orgHeader,
            UUID disputeId,
            DisputeOperation op,
            ResolveDisputeRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        DisputeEntity d = requireDisputeForUpdate(disputeId, tenant.organizationId());
        var prev = d.getStatus();
        DisputeStatus target = disputeStateMachine.validateTransition(prev, op);
        Instant now = clockProvider.now();

        d.resolveOrReject(target, request.resolutionOutcome().trim(), tenant.actorUserId(), tenant.actorEmail(), now);
        disputeRepository.saveAndFlush(d);

        String evtType = target == DisputeStatus.RESOLVED ? "DISPUTE_RESOLVED" : "DISPUTE_REJECTED";
        recordDisputeHistory(tenant.organizationId(), d.getId(), evtType,
                prev, target, tenant.actorUserId(), tenant.actorEmail(),
                request.resolutionOutcome().trim(), Map.of(), now);

        eventPublisher.publishEvent(new DisputeResolvedEvent(
                d.getId(), d.getOrganizationId(), d.getCustomerId(), d.getInvoiceId(),
                target, request.resolutionOutcome().trim(), now));
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                evtType, "DISPUTE", d.getId(),
                Map.of("outcome", request.resolutionOutcome().trim()), clientIp));
        metrics.recordDisputeResolved();
        return CreditsMapper.toDisputeResponse(d);
    }

    @Transactional
    public DisputeResponse closeDispute(String orgHeader, UUID disputeId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        DisputeEntity d = requireDisputeForUpdate(disputeId, tenant.organizationId());
        var prev = d.getStatus();
        disputeStateMachine.validateTransition(prev, DisputeOperation.CLOSE);
        Instant now = clockProvider.now();
        d.close(now);
        disputeRepository.saveAndFlush(d);
        recordDisputeHistory(tenant.organizationId(), d.getId(), "DISPUTE_CLOSED",
                prev, DisputeStatus.CLOSED, tenant.actorUserId(), tenant.actorEmail(),
                "Closed dispute", Map.of(), now);
        return CreditsMapper.toDisputeResponse(d);
    }

    // -------------------------------------------------------------------------
    // Correction Requests & Approval Workflow
    // -------------------------------------------------------------------------

    @Transactional
    public CorrectionRequestResponse createCorrectionRequest(
            String orgHeader,
            String idempotencyKey,
            CreateCorrectionRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        return commandIdempotencyApi.execute(
                "CORRECTION_CREATE:" + request.invoiceId(),
                tenant.organizationId(),
                idempotencyKey,
                request,
                201,
                CorrectionRequestResponse.class,
                properties.idempotencyTtl(),
                () -> doCreateCorrectionRequest(tenant, sanitizeKey(idempotencyKey), request, clientIp)
        ).response();
    }

    private CorrectionRequestResponse doCreateCorrectionRequest(
            CreditsOrganizationContextResolver.AuthorizedTenant tenant,
            String idempotencyKey,
            CreateCorrectionRequest request,
            String clientIp
    ) {
        InvoiceTraceResponse trace = invoiceQueryApi.findInvoiceTrace(tenant.organizationId(), request.invoiceId())
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.INVOICE_NOT_ELIGIBLE_FOR_CREDIT,
                        "Finalized invoice not found."
                ));
        var invoice = trace.invoice();

        if (request.disputeId() != null) {
            DisputeEntity dispute = requireDispute(request.disputeId(), tenant.organizationId());
            if (!dispute.getInvoiceId().equals(invoice.id())) {
                throw new CreditsException(
                        CreditsErrorCode.INVALID_CORRECTION_STATE,
                        "Dispute does not belong to target invoice."
                );
            }
        }

        List<UUID> sortedLines = request.targetLineIds() == null ? List.of() :
                request.targetLineIds().stream().distinct().sorted().toList();
        Set<UUID> validLineIds = trace.lines().stream().map(InvoiceLineResponse::id).collect(Collectors.toSet());
        for (UUID lineId : sortedLines) {
            if (!validLineIds.contains(lineId)) {
                throw new CreditsException(
                        CreditsErrorCode.INVALID_CREDIT_NOTE_LINES,
                        "Referenced invoice line " + lineId + " does not belong to invoice " + invoice.id()
                );
            }
        }
        String scopeKey = sortedLines.isEmpty()
                ? "INVOICE_LEVEL"
                : sortedLines.stream().map(UUID::toString).collect(Collectors.joining(","));
        if (scopeKey.length() > 160) {
            scopeKey = scopeKey.substring(0, 160);
        }

        lockHelper.ensureInvoiceSummaryExists(invoice);
        InvoiceCreditSummaryEntity summary = summaryRepository
                .findByInvoiceIdAndOrganizationIdForUpdate(invoice.id(), tenant.organizationId())
                .orElseThrow();

        if (correctionRepository.existsActiveForInvoiceScope(invoice.id(), scopeKey)) {
            throw new CreditsException(
                    CreditsErrorCode.DUPLICATE_ACTIVE_CORRECTION,
                    "An active correction request already targets this invoice line scope."
            );
        }

        Money reservedSub = Money.of(summary.getCreditNoteSubtotal()
                .add(creditNoteRepository.sumUnfinalizedReservedSubtotalByInvoice(invoice.id())), invoice.currency());
        Money reservedTax = Money.of(summary.getCreditNoteTax()
                .add(creditNoteRepository.sumUnfinalizedReservedTaxByInvoice(invoice.id())), invoice.currency());
        Money reservedTotal = Money.of(summary.getCreditNoteTotal()
                .add(creditNoteRepository.sumUnfinalizedReservedTotalByInvoice(invoice.id())), invoice.currency());

        UUID primaryLineId = sortedLines.size() == 1 ? sortedLines.get(0) : null;
        var computed = creditNoteCalculator.compute(
                invoice, trace.lines(), trace.taxLines(),
                reservedSub, reservedTax, reservedTotal,
                List.of(new CreditNoteCalculator.RequestedLine(
                        primaryLineId,
                        request.reason().trim(),
                        null,
                        request.proposedSubtotalAmount(),
                        request.proposedTaxAmount(),
                        request.isIncludeHistoricalTax()
                ))
        );

        Instant now = clockProvider.now();
        UUID reqId = UuidV7Generator.next();
        CorrectionRequestEntity entity = new CorrectionRequestEntity(
                reqId,
                tenant.organizationId(),
                invoice.customerId(),
                invoice.id(),
                request.disputeId(),
                sortedLines,
                scopeKey,
                invoice.currency(),
                request.settlementType(),
                computed.subtotalAmount().amount(),
                computed.taxAmount().amount(),
                computed.totalAmount().amount(),
                request.reason().trim(),
                request.supportingEvidence(),
                tenant.actorUserId(),
                tenant.actorEmail(),
                idempotencyKey,
                now
        );

        try {
            correctionRepository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException ex) {
            throw new CreditsException(
                    CreditsErrorCode.DUPLICATE_ACTIVE_CORRECTION,
                    "An active correction request already exists for this invoice line scope.",
                    ex
            );
        }

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "CORRECTION_REQUEST_CREATED", "CORRECTION_REQUEST", reqId,
                Map.of("invoiceId", invoice.id().toString(), "total", computed.totalAmount().amount().toPlainString()),
                clientIp
        ));
        return CreditsMapper.toCorrectionResponse(entity, List.of());
    }

    @Transactional(readOnly = true)
    public PagedResponse<CorrectionRequestResponse> listCorrectionRequests(
            String orgHeader,
            UUID customerId,
            UUID invoiceId,
            CorrectionRequestStatus status,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<CorrectionRequestEntity> rows = correctionRepository.searchCorrectionRequests(
                tenant.organizationId(), customerId, invoiceId, status, pageable);
        return PagedResponse.from(rows.map(c -> CreditsMapper.toCorrectionResponse(
                c, approvalRepository.findByCorrectionRequestIdOrderByDecidedAtAscIdAsc(c.getId()))));
    }

    @Transactional(readOnly = true)
    public CorrectionRequestResponse getCorrectionRequest(String orgHeader, UUID requestId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        CorrectionRequestEntity c = requireCorrection(requestId, tenant.organizationId());
        return CreditsMapper.toCorrectionResponse(
                c, approvalRepository.findByCorrectionRequestIdOrderByDecidedAtAscIdAsc(c.getId()));
    }

    @Transactional
    public CorrectionRequestResponse approveCorrectionRequest(
            String orgHeader,
            UUID requestId,
            DecisionCorrectionRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        CorrectionRequestEntity c = requireCorrectionForUpdate(requestId, tenant.organizationId());
        if (c.getStatus() != CorrectionRequestStatus.PENDING_REVIEW) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_CORRECTION_STATE,
                    "Only PENDING_REVIEW correction requests can be approved (current: " + c.getStatus() + ")."
            );
        }
        Instant now = clockProvider.now();
        String notes = request != null ? request.notes() : null;
        c.approve(tenant.actorUserId(), tenant.actorEmail(), notes, now);
        correctionRepository.saveAndFlush(c);

        approvalRepository.saveAndFlush(new CorrectionApprovalEntity(
                UuidV7Generator.next(), tenant.organizationId(), c.getId(),
                CorrectionApprovalDecision.APPROVED, tenant.actorUserId(), tenant.actorEmail(), notes, now, now
        ));
        metrics.recordCorrectionApproved();
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "CORRECTION_REQUEST_APPROVED", "CORRECTION_REQUEST", c.getId(), Map.of(), clientIp));
        return CreditsMapper.toCorrectionResponse(
                c, approvalRepository.findByCorrectionRequestIdOrderByDecidedAtAscIdAsc(c.getId()));
    }

    @Transactional
    public CorrectionRequestResponse rejectCorrectionRequest(
            String orgHeader,
            UUID requestId,
            DecisionCorrectionRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        CorrectionRequestEntity c = requireCorrectionForUpdate(requestId, tenant.organizationId());
        if (c.getStatus() != CorrectionRequestStatus.PENDING_REVIEW) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_CORRECTION_STATE,
                    "Only PENDING_REVIEW correction requests can be rejected (current: " + c.getStatus() + ")."
            );
        }
        Instant now = clockProvider.now();
        String notes = request != null ? request.notes() : null;
        c.reject(tenant.actorUserId(), tenant.actorEmail(), notes, now);
        correctionRepository.saveAndFlush(c);

        approvalRepository.saveAndFlush(new CorrectionApprovalEntity(
                UuidV7Generator.next(), tenant.organizationId(), c.getId(),
                CorrectionApprovalDecision.REJECTED, tenant.actorUserId(), tenant.actorEmail(), notes, now, now
        ));
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "CORRECTION_REQUEST_REJECTED", "CORRECTION_REQUEST", c.getId(), Map.of(), clientIp));
        return CreditsMapper.toCorrectionResponse(
                c, approvalRepository.findByCorrectionRequestIdOrderByDecidedAtAscIdAsc(c.getId()));
    }

    @Transactional
    public CorrectionRequestResponse executeCorrectionRequest(
            String orgHeader,
            UUID requestId,
            String idempotencyKey,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        return commandIdempotencyApi.execute(
                "CORRECTION_EXECUTE:" + requestId,
                tenant.organizationId(),
                idempotencyKey,
                Map.of("requestId", requestId.toString()),
                200,
                CorrectionRequestResponse.class,
                properties.idempotencyTtl(),
                () -> {
                    try {
                        return doExecuteCorrection(tenant, requestId, sanitizeKey(idempotencyKey), clientIp);
                    } catch (RuntimeException ex) {
                        metrics.recordCorrectionFailure();
                        throw ex;
                    }
                }
        ).response();
    }

    private CorrectionRequestResponse doExecuteCorrection(
            CreditsOrganizationContextResolver.AuthorizedTenant tenant,
            UUID requestId,
            String idempotencyKey,
            String clientIp
    ) {
        CorrectionRequestEntity c = requireCorrectionForUpdate(requestId, tenant.organizationId());
        if (c.getStatus() != CorrectionRequestStatus.APPROVED) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_CORRECTION_STATE,
                    "Only APPROVED correction requests can be executed (current: " + c.getStatus() + ")."
            );
        }

        UUID primaryLineId = c.getTargetLineIds().size() == 1 ? c.getTargetLineIds().get(0) : null;
        CreateCreditNoteRequest cnReq = new CreateCreditNoteRequest(
                c.getSettlementType(),
                c.getReason(),
                List.of(new CreditNoteLineRequest(
                        primaryLineId,
                        c.getReason(),
                        null,
                        c.getProposedSubtotalAmount(),
                        c.getProposedTaxAmount(),
                        false
                )),
                false
        );

        CreditNoteResponse createdCn = creditNoteService.createCreditNoteInternal(
                tenant.organizationId(),
                c.getInvoiceId(),
                c.getId(),
                CreditNoteStatus.APPROVED,
                cnReq,
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.actorEmail(),
                idempotencyKey != null ? "CORR_CN:" + idempotencyKey : null,
                clientIp
        );
        CreditNoteResponse finalizedCn = creditNoteService.finalizeCreditNoteInternal(
                tenant.organizationId(),
                createdCn.id(),
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.actorEmail(),
                clientIp
        );

        Instant now = clockProvider.now();
        c.markExecuted(finalizedCn.id(), now);
        correctionRepository.saveAndFlush(c);

        outboxWriter.enqueue(new OutboxCommand(
                "CORRECTION_REQUEST",
                c.getId(),
                "correction.executed",
                Map.of(
                        "correctionRequestId", c.getId().toString(),
                        "creditNoteId", finalizedCn.id().toString(),
                        "invoiceId", c.getInvoiceId().toString(),
                        "totalAmount", finalizedCn.totalAmount()
                )
        ));
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "CORRECTION_REQUEST_EXECUTED", "CORRECTION_REQUEST", c.getId(),
                Map.of("resultingCreditNoteId", finalizedCn.id().toString()), clientIp));
        return CreditsMapper.toCorrectionResponse(
                c, approvalRepository.findByCorrectionRequestIdOrderByDecidedAtAscIdAsc(c.getId()));
    }

    private void recordDisputeHistory(
            UUID orgId,
            UUID disputeId,
            String eventType,
            DisputeStatus fromStatus,
            DisputeStatus toStatus,
            UUID actorUserId,
            String actorIdentity,
            String reason,
            Map<String, Object> metadata,
            Instant now
    ) {
        disputeHistoryRepository.save(new DisputeHistoryEntity(
                UuidV7Generator.next(), orgId, disputeId, eventType, fromStatus, toStatus,
                actorUserId, actorIdentity, reason, metadata, now
        ));
    }

    private DisputeEntity requireDispute(UUID disputeId, UUID orgId) {
        return disputeRepository.findByIdAndOrganizationId(disputeId, orgId)
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.DISPUTE_NOT_FOUND,
                        "Billing dispute not found."
                ));
    }

    private DisputeEntity requireDisputeForUpdate(UUID disputeId, UUID orgId) {
        return disputeRepository.findByIdAndOrganizationIdForUpdate(disputeId, orgId)
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.DISPUTE_NOT_FOUND,
                        "Billing dispute not found."
                ));
    }

    private CorrectionRequestEntity requireCorrection(UUID id, UUID orgId) {
        return correctionRepository.findByIdAndOrganizationId(id, orgId)
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.CORRECTION_REQUEST_NOT_FOUND,
                        "Correction request not found."
                ));
    }

    private CorrectionRequestEntity requireCorrectionForUpdate(UUID id, UUID orgId) {
        return correctionRepository.findByIdAndOrganizationIdForUpdate(id, orgId)
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.CORRECTION_REQUEST_NOT_FOUND,
                        "Correction request not found."
                ));
    }

    private String sanitizeKey(String idempotencyKey) {
        return (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey.trim();
    }
}
