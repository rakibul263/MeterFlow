package com.meterflow.credits.application;

import com.meterflow.credits.api.ApproveCreditNoteRequest;
import com.meterflow.credits.api.CreateCreditNoteRequest;
import com.meterflow.credits.api.CreditGrantCategory;
import com.meterflow.credits.api.CreditGrantSourceType;
import com.meterflow.credits.api.CreditLedgerTransactionType;
import com.meterflow.credits.api.CreditNoteFinalizedEvent;
import com.meterflow.credits.api.CreditNoteResponse;
import com.meterflow.credits.api.CreditNoteSettlementType;
import com.meterflow.credits.api.CreditNoteStatus;
import com.meterflow.credits.domain.CreditAccountStateMachine;
import com.meterflow.credits.domain.CreditNoteCalculator;
import com.meterflow.credits.domain.CreditNoteNumber;
import com.meterflow.credits.domain.CreditNoteStateMachine;
import com.meterflow.credits.domain.CreditsErrorCode;
import com.meterflow.credits.domain.CreditsException;
import com.meterflow.credits.infrastructure.persistence.CreditAccountEntity;
import com.meterflow.credits.infrastructure.persistence.CreditAccountJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditGrantEntity;
import com.meterflow.credits.infrastructure.persistence.CreditGrantJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditLedgerEntryEntity;
import com.meterflow.credits.infrastructure.persistence.CreditLedgerEntryJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditNoteEntity;
import com.meterflow.credits.infrastructure.persistence.CreditNoteJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditNoteLineEntity;
import com.meterflow.credits.infrastructure.persistence.CreditNoteLineJpaRepository;
import com.meterflow.credits.infrastructure.persistence.InvoiceCreditSummaryEntity;
import com.meterflow.credits.infrastructure.persistence.InvoiceCreditSummaryJpaRepository;
import com.meterflow.credits.infrastructure.persistence.JdbcCreditNoteNumberAllocator;
import com.meterflow.credits.infrastructure.persistence.JdbcCreditsLockHelper;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.invoicing.api.InvoiceQueryApi;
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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Manages invoice correction credit notes, multi-step approval, sequential allocation,
 * strict finalized immutability, and explicit receivable vs wallet settlement effects.
 */
@Service
public class CreditNoteService {

    private final InvoiceQueryApi invoiceQueryApi;
    private final CreditNoteJpaRepository creditNoteRepository;
    private final CreditNoteLineJpaRepository creditNoteLineRepository;
    private final InvoiceCreditSummaryJpaRepository summaryRepository;
    private final CreditAccountJpaRepository accountRepository;
    private final CreditGrantJpaRepository grantRepository;
    private final CreditLedgerEntryJpaRepository ledgerRepository;
    private final CreditAccountAndGrantService accountService;
    private final JdbcCreditsLockHelper lockHelper;
    private final JdbcCreditNoteNumberAllocator numberAllocator;
    private final CreditNoteCalculator calculator;
    private final CreditNoteStateMachine stateMachine;
    private final CreditAccountStateMachine accountStateMachine;
    private final CreditsOrganizationContextResolver contextResolver;
    private final CommandIdempotencyApi commandIdempotencyApi;
    private final AuditRecorder auditRecorder;
    private final OutboxWriter outboxWriter;
    private final ApplicationEventPublisher eventPublisher;
    private final ClockProvider clockProvider;
    private final CreditMetrics metrics;
    private final MeterFlowCreditsProperties properties;

    public CreditNoteService(
            InvoiceQueryApi invoiceQueryApi,
            CreditNoteJpaRepository creditNoteRepository,
            CreditNoteLineJpaRepository creditNoteLineRepository,
            InvoiceCreditSummaryJpaRepository summaryRepository,
            CreditAccountJpaRepository accountRepository,
            CreditGrantJpaRepository grantRepository,
            CreditLedgerEntryJpaRepository ledgerRepository,
            CreditAccountAndGrantService accountService,
            JdbcCreditsLockHelper lockHelper,
            JdbcCreditNoteNumberAllocator numberAllocator,
            CreditNoteCalculator calculator,
            CreditNoteStateMachine stateMachine,
            CreditAccountStateMachine accountStateMachine,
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
        this.creditNoteRepository = creditNoteRepository;
        this.creditNoteLineRepository = creditNoteLineRepository;
        this.summaryRepository = summaryRepository;
        this.accountRepository = accountRepository;
        this.grantRepository = grantRepository;
        this.ledgerRepository = ledgerRepository;
        this.accountService = accountService;
        this.lockHelper = lockHelper;
        this.numberAllocator = numberAllocator;
        this.calculator = calculator;
        this.stateMachine = stateMachine;
        this.accountStateMachine = accountStateMachine;
        this.contextResolver = contextResolver;
        this.commandIdempotencyApi = commandIdempotencyApi;
        this.auditRecorder = auditRecorder;
        this.outboxWriter = outboxWriter;
        this.eventPublisher = eventPublisher;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public PagedResponse<CreditNoteResponse> listCreditNotes(
            String orgHeader,
            UUID customerId,
            UUID invoiceId,
            CreditNoteStatus status,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<CreditNoteEntity> rows = creditNoteRepository.searchCreditNotes(
                tenant.organizationId(), customerId, invoiceId, status, pageable);
        return PagedResponse.from(rows.map(n -> CreditsMapper.toCreditNoteResponse(
                n, creditNoteLineRepository.findByCreditNoteIdOrderByLineNumberAsc(n.getId()))));
    }

    @Transactional(readOnly = true)
    public CreditNoteResponse getCreditNote(String orgHeader, UUID creditNoteId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        CreditNoteEntity cn = requireCreditNote(creditNoteId, tenant.organizationId());
        return CreditsMapper.toCreditNoteResponse(
                cn, creditNoteLineRepository.findByCreditNoteIdOrderByLineNumberAsc(cn.getId()));
    }

    @Transactional
    public CreditNoteResponse createCreditNote(
            String orgHeader,
            UUID invoiceId,
            String idempotencyKey,
            CreateCreditNoteRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        return commandIdempotencyApi.execute(
                "CREDIT_NOTE_CREATE:" + invoiceId,
                tenant.organizationId(),
                idempotencyKey,
                request,
                201,
                CreditNoteResponse.class,
                properties.idempotencyTtl(),
                () -> createCreditNoteInternal(
                        tenant.organizationId(),
                        invoiceId,
                        null,
                        request.isSubmitImmediately() ? CreditNoteStatus.PENDING_APPROVAL : CreditNoteStatus.DRAFT,
                        request,
                        tenant.actorUserId(),
                        tenant.actorRole(),
                        tenant.actorEmail(),
                        sanitizeKey(idempotencyKey),
                        clientIp
                )
        ).response();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public CreditNoteResponse createCreditNoteInternal(
            UUID organizationId,
            UUID invoiceId,
            UUID correctionRequestId,
            CreditNoteStatus initialStatus,
            CreateCreditNoteRequest request,
            UUID actorUserId,
            String actorRole,
            String actorIdentity,
            String idempotencyKey,
            String clientIp
    ) {
        InvoiceTraceResponse trace = invoiceQueryApi.findInvoiceTrace(organizationId, invoiceId)
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.INVOICE_NOT_ELIGIBLE_FOR_CREDIT,
                        "Finalized invoice not found in organization."
                ));
        var invoice = trace.invoice();

        lockHelper.ensureInvoiceSummaryExists(invoice);
        InvoiceCreditSummaryEntity summary = summaryRepository
                .findByInvoiceIdAndOrganizationIdForUpdate(invoice.id(), organizationId)
                .orElseThrow();

        Money reservedSub = Money.of(summary.getCreditNoteSubtotal()
                .add(creditNoteRepository.sumUnfinalizedReservedSubtotalByInvoice(invoice.id())), invoice.currency());
        Money reservedTax = Money.of(summary.getCreditNoteTax()
                .add(creditNoteRepository.sumUnfinalizedReservedTaxByInvoice(invoice.id())), invoice.currency());
        Money reservedTotal = Money.of(summary.getCreditNoteTotal()
                .add(creditNoteRepository.sumUnfinalizedReservedTotalByInvoice(invoice.id())), invoice.currency());

        List<CreditNoteCalculator.RequestedLine> reqLines = request.lines().stream()
                .map(l -> new CreditNoteCalculator.RequestedLine(
                        l.originalInvoiceLineId(),
                        l.description(),
                        l.quantity(),
                        l.subtotalAmount(),
                        l.explicitTaxAmount(),
                        l.isIncludeHistoricalTax()))
                .toList();

        var computed = calculator.compute(
                invoice, trace.lines(), trace.taxLines(),
                reservedSub, reservedTax, reservedTotal, reqLines
        );

        Instant now = clockProvider.now();
        UUID cnId = UuidV7Generator.next();
        CreditNoteEntity cn = new CreditNoteEntity(
                cnId,
                organizationId,
                invoice.customerId(),
                invoice.id(),
                correctionRequestId,
                invoice.currency(),
                request.settlementType(),
                initialStatus,
                computed.subtotalAmount().amount(),
                computed.taxAmount().amount(),
                computed.totalAmount().amount(),
                request.reason().trim(),
                actorUserId,
                actorIdentity,
                idempotencyKey,
                now
        );
        if (initialStatus == CreditNoteStatus.APPROVED) {
            cn.approve(actorUserId, actorIdentity, now);
        }
        creditNoteRepository.saveAndFlush(cn);

        List<CreditNoteLineEntity> savedLines = new ArrayList<>(computed.lines().size());
        for (CreditNoteCalculator.ComputedLine cl : computed.lines()) {
            CreditNoteLineEntity le = new CreditNoteLineEntity(
                    UuidV7Generator.next(),
                    cnId,
                    organizationId,
                    cl.lineNumber(),
                    cl.originalInvoiceLineId(),
                    cl.description(),
                    cl.quantity(),
                    cl.subtotalAmount().amount(),
                    cl.taxAmount().amount(),
                    cl.totalAmount().amount(),
                    cl.taxRuleId(),
                    cl.taxRateSnapshot(),
                    computed.currency(),
                    cl.metadata(),
                    now
            );
            creditNoteLineRepository.save(le);
            savedLines.add(le);
        }
        creditNoteLineRepository.flush();

        auditRecorder.record(new AuditEventCommand(
                actorUserId, actorRole, organizationId,
                "CREDIT_NOTE_CREATED", "CREDIT_NOTE", cnId,
                Map.of("invoiceId", invoice.id().toString(), "totalAmount", computed.totalAmount().amount().toPlainString()),
                clientIp
        ));
        metrics.recordCreditNoteRequested();
        return CreditsMapper.toCreditNoteResponse(cn, savedLines);
    }

    @Transactional
    public CreditNoteResponse submitCreditNote(String orgHeader, UUID creditNoteId, String clientIp) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        CreditNoteEntity cn = requireCreditNoteForUpdate(creditNoteId, tenant.organizationId());
        stateMachine.assertSubmittable(cn.getStatus());
        cn.submitForApproval(clockProvider.now());
        creditNoteRepository.saveAndFlush(cn);
        return CreditsMapper.toCreditNoteResponse(cn, creditNoteLineRepository.findByCreditNoteIdOrderByLineNumberAsc(cn.getId()));
    }

    @Transactional
    public CreditNoteResponse approveCreditNote(
            String orgHeader,
            UUID creditNoteId,
            ApproveCreditNoteRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        CreditNoteEntity cn = requireCreditNoteForUpdate(creditNoteId, tenant.organizationId());
        stateMachine.assertApprovable(cn.getStatus());
        cn.approve(tenant.actorUserId(), tenant.actorEmail(), clockProvider.now());
        creditNoteRepository.saveAndFlush(cn);
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "CREDIT_NOTE_APPROVED", "CREDIT_NOTE", cn.getId(),
                Map.of("notes", request != null && request.notes() != null ? request.notes() : ""),
                clientIp
        ));
        return CreditsMapper.toCreditNoteResponse(cn, creditNoteLineRepository.findByCreditNoteIdOrderByLineNumberAsc(cn.getId()));
    }

    @Transactional
    public CreditNoteResponse voidCreditNote(String orgHeader, UUID creditNoteId, String clientIp) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        CreditNoteEntity cn = requireCreditNoteForUpdate(creditNoteId, tenant.organizationId());
        stateMachine.assertVoidable(cn.getStatus());
        cn.voidNote(clockProvider.now());
        creditNoteRepository.saveAndFlush(cn);
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "CREDIT_NOTE_VOIDED", "CREDIT_NOTE", cn.getId(), Map.of(), clientIp
        ));
        return CreditsMapper.toCreditNoteResponse(cn, creditNoteLineRepository.findByCreditNoteIdOrderByLineNumberAsc(cn.getId()));
    }

    @Transactional
    public CreditNoteResponse finalizeCreditNote(
            String orgHeader,
            UUID creditNoteId,
            String idempotencyKey,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        return commandIdempotencyApi.execute(
                "CREDIT_NOTE_FINALIZE:" + creditNoteId,
                tenant.organizationId(),
                idempotencyKey,
                Map.of("creditNoteId", creditNoteId.toString()),
                200,
                CreditNoteResponse.class,
                properties.idempotencyTtl(),
                () -> finalizeCreditNoteInternal(
                        tenant.organizationId(),
                        creditNoteId,
                        tenant.actorUserId(),
                        tenant.actorRole(),
                        tenant.actorEmail(),
                        clientIp
                )
        ).response();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public CreditNoteResponse finalizeCreditNoteInternal(
            UUID organizationId,
            UUID creditNoteId,
            UUID actorUserId,
            String actorRole,
            String actorIdentity,
            String clientIp
    ) {
        CreditNoteEntity cn = requireCreditNoteForUpdate(creditNoteId, organizationId);
        stateMachine.assertFinalizable(cn.getStatus());

        var invoice = invoiceQueryApi.findInvoice(organizationId, cn.getInvoiceId())
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.INVOICE_NOT_ELIGIBLE_FOR_CREDIT,
                        "Referenced invoice not found."
                ));

        lockHelper.ensureInvoiceSummaryExists(invoice);
        InvoiceCreditSummaryEntity summary = summaryRepository
                .findByInvoiceIdAndOrganizationIdForUpdate(invoice.id(), organizationId)
                .orElseThrow();

        if (summary.getCreditNoteTotal().add(cn.getTotalAmount()).compareTo(summary.getInvoiceGrandTotal()) > 0
                || summary.getCreditNoteSubtotal().add(cn.getSubtotalAmount()).compareTo(summary.getInvoiceSubtotal()) > 0
                || summary.getCreditNoteTax().add(cn.getTaxAmount()).compareTo(summary.getInvoiceTaxTotal()) > 0) {
            throw new CreditsException(
                    CreditsErrorCode.EXCEEDS_CORRECTABLE_AMOUNT,
                    "Finalizing this credit note would exceed the invoice's remaining correctable amount."
            );
        }

        if (cn.getSettlementType() == CreditNoteSettlementType.REDUCE_INVOICE_RECEIVABLE
                && summary.remainingOutstandingAmount().compareTo(cn.getTotalAmount()) < 0) {
            throw new CreditsException(
                    CreditsErrorCode.EXCEEDS_INVOICE_OUTSTANDING,
                    "REDUCE_INVOICE_RECEIVABLE credit note (" + cn.getTotalAmount()
                            + ") exceeds remaining unpaid receivable (" + summary.remainingOutstandingAmount()
                            + "); reverse applied wallet credit or use GRANT_TO_CREDIT_ACCOUNT / REFUND_ELIGIBLE."
            );
        }

        Instant now = clockProvider.now();
        CreditAccountEntity account = accountService.lockOrCreateAccount(organizationId, cn.getCustomerId(), cn.getCurrency());
        if (cn.getSettlementType() == CreditNoteSettlementType.GRANT_TO_CREDIT_ACCOUNT) {
            accountStateMachine.assertCanAcceptTransaction(account.getStatus(), false);
        }

        CreditNoteNumber allocatedNumber = numberAllocator.allocateNext(
                organizationId, properties.creditNoteNumberPrefix(), now);

        UUID createdGrantId = null;
        UUID ledgerId = UuidV7Generator.next();
        BigDecimal walletDelta = BigDecimal.ZERO.setScale(cn.getCurrency().minorUnitScale());
        CreditLedgerTransactionType txType = CreditLedgerTransactionType.CREDIT_NOTE_ISSUED;

        if (cn.getSettlementType() == CreditNoteSettlementType.GRANT_TO_CREDIT_ACCOUNT) {
            createdGrantId = UuidV7Generator.next();
            CreditGrantEntity cnGrant = new CreditGrantEntity(
                    createdGrantId,
                    organizationId,
                    cn.getCustomerId(),
                    account.getId(),
                    CreditGrantSourceType.CREDIT_NOTE_CREDIT,
                    CreditGrantCategory.COMPENSATION,
                    cn.getCurrency(),
                    cn.getTotalAmount(),
                    null,
                    null,
                    true,
                    cn.getId(),
                    "Wallet credit funded by finalized Credit Note " + allocatedNumber.value(),
                    actorUserId,
                    actorIdentity,
                    "CN_GRANT:" + cn.getId(),
                    now
            );
            grantRepository.saveAndFlush(cnGrant);
            account.applyGrant(cn.getTotalAmount(), now);
            accountRepository.saveAndFlush(account);
            walletDelta = cn.getTotalAmount();
        } else if (cn.getSettlementType() == CreditNoteSettlementType.REDUCE_INVOICE_RECEIVABLE) {
            txType = CreditLedgerTransactionType.CREDIT_NOTE_APPLIED;
        }

        ledgerRepository.saveAndFlush(new CreditLedgerEntryEntity(
                ledgerId,
                organizationId,
                cn.getCustomerId(),
                account.getId(),
                txType,
                cn.getTotalAmount(),
                walletDelta,
                account.getAvailableBalanceAmount(),
                cn.getCurrency(),
                "CREDIT_NOTE",
                cn.getId(),
                null,
                "CN_FINALIZE:" + cn.getId(),
                "Finalized credit note " + allocatedNumber.value() + " (" + cn.getSettlementType().name() + ")",
                actorUserId,
                actorIdentity,
                now,
                Map.of(
                        "creditNoteNumber", allocatedNumber.value(),
                        "invoiceId", cn.getInvoiceId().toString(),
                        "settlementType", cn.getSettlementType().name()
                ),
                now
        ));

        summary.applyFinalizedCreditNote(
                cn.getSubtotalAmount(), cn.getTaxAmount(), cn.getTotalAmount(), cn.getSettlementType(), now);
        summaryRepository.saveAndFlush(summary);

        cn.markFinalized(allocatedNumber.value(), createdGrantId, ledgerId, now);
        creditNoteRepository.saveAndFlush(cn);

        eventPublisher.publishEvent(new CreditNoteFinalizedEvent(
                cn.getId(), allocatedNumber.value(), organizationId, cn.getCustomerId(),
                cn.getInvoiceId(), cn.getSettlementType(), cn.getCurrency(),
                cn.getSubtotalAmount(), cn.getTaxAmount(), cn.getTotalAmount(), now
        ));
        outboxWriter.enqueue(new OutboxCommand(
                "CREDIT_NOTE",
                cn.getId(),
                "credit_note.finalized",
                Map.of(
                        "creditNoteId", cn.getId().toString(),
                        "creditNoteNumber", allocatedNumber.value(),
                        "invoiceId", cn.getInvoiceId().toString(),
                        "organizationId", organizationId.toString(),
                        "customerId", cn.getCustomerId().toString(),
                        "settlementType", cn.getSettlementType().name(),
                        "totalAmount", cn.getTotalAmount(),
                        "currency", cn.getCurrency().name()
                )
        ));
        auditRecorder.record(new AuditEventCommand(
                actorUserId, actorRole, organizationId,
                "CREDIT_NOTE_FINALIZED", "CREDIT_NOTE", cn.getId(),
                Map.of("creditNoteNumber", allocatedNumber.value(), "totalAmount", cn.getTotalAmount().toPlainString()),
                clientIp
        ));
        metrics.recordCreditNoteFinalized();

        return CreditsMapper.toCreditNoteResponse(
                cn, creditNoteLineRepository.findByCreditNoteIdOrderByLineNumberAsc(cn.getId()));
    }

    private CreditNoteEntity requireCreditNote(UUID id, UUID orgId) {
        return creditNoteRepository.findByIdAndOrganizationId(id, orgId)
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.CREDIT_NOTE_NOT_FOUND,
                        "Credit note not found."
                ));
    }

    private CreditNoteEntity requireCreditNoteForUpdate(UUID id, UUID orgId) {
        return creditNoteRepository.findByIdAndOrganizationIdForUpdate(id, orgId)
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.CREDIT_NOTE_NOT_FOUND,
                        "Credit note not found."
                ));
    }

    private String sanitizeKey(String idempotencyKey) {
        return (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey.trim();
    }
}
