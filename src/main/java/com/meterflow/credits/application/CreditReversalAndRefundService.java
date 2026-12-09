package com.meterflow.credits.application;

import com.meterflow.credits.api.CreateRefundRecordRequest;
import com.meterflow.credits.api.CreditLedgerTransactionType;
import com.meterflow.credits.api.CreditNoteSettlementType;
import com.meterflow.credits.api.CreditReversalResponse;
import com.meterflow.credits.api.CreditReversalTargetType;
import com.meterflow.credits.api.CreditReversedEvent;
import com.meterflow.credits.api.RefundRecordResponse;
import com.meterflow.credits.api.ReverseCreditOperationRequest;
import com.meterflow.credits.domain.CreditAccountStateMachine;
import com.meterflow.credits.domain.CreditLedgerCalculator;
import com.meterflow.credits.domain.CreditNoteStateMachine;
import com.meterflow.credits.domain.CreditsErrorCode;
import com.meterflow.credits.domain.CreditsException;
import com.meterflow.credits.infrastructure.persistence.CreditAccountEntity;
import com.meterflow.credits.infrastructure.persistence.CreditAccountJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditApplicationAllocationEntity;
import com.meterflow.credits.infrastructure.persistence.CreditApplicationAllocationJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditApplicationEntity;
import com.meterflow.credits.infrastructure.persistence.CreditApplicationJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditGrantEntity;
import com.meterflow.credits.infrastructure.persistence.CreditGrantJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditLedgerEntryEntity;
import com.meterflow.credits.infrastructure.persistence.CreditLedgerEntryJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditNoteEntity;
import com.meterflow.credits.infrastructure.persistence.CreditNoteJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditReversalEntity;
import com.meterflow.credits.infrastructure.persistence.CreditReversalJpaRepository;
import com.meterflow.credits.infrastructure.persistence.InvoiceCreditSummaryEntity;
import com.meterflow.credits.infrastructure.persistence.InvoiceCreditSummaryJpaRepository;
import com.meterflow.credits.infrastructure.persistence.RefundRecordEntity;
import com.meterflow.credits.infrastructure.persistence.RefundRecordJpaRepository;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CommandIdempotencyApi;
import com.meterflow.shared.api.OutboxCommand;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.domain.Money;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Compensating financial reversals (grants, invoice applications, finalized credit notes) and
 * Phase 10-ready refund request records preserving immutable ledger and finalized document history.
 */
@Service
public class CreditReversalAndRefundService {

    private final CreditAccountJpaRepository accountRepository;
    private final CreditGrantJpaRepository grantRepository;
    private final CreditApplicationJpaRepository applicationRepository;
    private final CreditApplicationAllocationJpaRepository allocationRepository;
    private final CreditNoteJpaRepository creditNoteRepository;
    private final InvoiceCreditSummaryJpaRepository summaryRepository;
    private final CreditLedgerEntryJpaRepository ledgerRepository;
    private final CreditReversalJpaRepository reversalRepository;
    private final RefundRecordJpaRepository refundRepository;
    private final CreditAccountStateMachine accountStateMachine;
    private final CreditNoteStateMachine creditNoteStateMachine;
    private final CreditLedgerCalculator ledgerCalculator;
    private final CreditsOrganizationContextResolver contextResolver;
    private final CommandIdempotencyApi commandIdempotencyApi;
    private final AuditRecorder auditRecorder;
    private final OutboxWriter outboxWriter;
    private final ApplicationEventPublisher eventPublisher;
    private final ClockProvider clockProvider;
    private final CreditMetrics metrics;
    private final MeterFlowCreditsProperties properties;

    public CreditReversalAndRefundService(
            CreditAccountJpaRepository accountRepository,
            CreditGrantJpaRepository grantRepository,
            CreditApplicationJpaRepository applicationRepository,
            CreditApplicationAllocationJpaRepository allocationRepository,
            CreditNoteJpaRepository creditNoteRepository,
            InvoiceCreditSummaryJpaRepository summaryRepository,
            CreditLedgerEntryJpaRepository ledgerRepository,
            CreditReversalJpaRepository reversalRepository,
            RefundRecordJpaRepository refundRepository,
            CreditAccountStateMachine accountStateMachine,
            CreditNoteStateMachine creditNoteStateMachine,
            CreditLedgerCalculator ledgerCalculator,
            CreditsOrganizationContextResolver contextResolver,
            CommandIdempotencyApi commandIdempotencyApi,
            AuditRecorder auditRecorder,
            OutboxWriter outboxWriter,
            ApplicationEventPublisher eventPublisher,
            ClockProvider clockProvider,
            CreditMetrics metrics,
            MeterFlowCreditsProperties properties
    ) {
        this.accountRepository = accountRepository;
        this.grantRepository = grantRepository;
        this.applicationRepository = applicationRepository;
        this.allocationRepository = allocationRepository;
        this.creditNoteRepository = creditNoteRepository;
        this.summaryRepository = summaryRepository;
        this.ledgerRepository = ledgerRepository;
        this.reversalRepository = reversalRepository;
        this.refundRepository = refundRepository;
        this.accountStateMachine = accountStateMachine;
        this.creditNoteStateMachine = creditNoteStateMachine;
        this.ledgerCalculator = ledgerCalculator;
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
    public CreditReversalResponse reverseGrant(
            String orgHeader,
            UUID grantId,
            String idempotencyKey,
            ReverseCreditOperationRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        return commandIdempotencyApi.execute(
                "REVERSE_GRANT:" + grantId,
                tenant.organizationId(),
                idempotencyKey,
                request,
                201,
                CreditReversalResponse.class,
                properties.idempotencyTtl(),
                () -> doReverseGrant(tenant, grantId, sanitizeKey(idempotencyKey), request, clientIp)
        ).response();
    }

    private CreditReversalResponse doReverseGrant(
            CreditsOrganizationContextResolver.AuthorizedTenant tenant,
            UUID grantId,
            String idempotencyKey,
            ReverseCreditOperationRequest request,
            String clientIp
    ) {
        CreditGrantEntity lookup = grantRepository.findByIdAndOrganizationId(grantId, tenant.organizationId())
                .orElseThrow(() -> new CreditsException(CreditsErrorCode.CREDIT_GRANT_NOT_FOUND, "Credit grant not found."));

        // Deadlock-free order: CreditAccount -> CreditGrant
        CreditAccountEntity account = accountRepository
                .findByIdAndOrganizationIdForUpdate(lookup.getCreditAccountId(), tenant.organizationId())
                .orElseThrow();
        accountStateMachine.assertCanAcceptTransaction(account.getStatus(), false);

        CreditGrantEntity grant = grantRepository
                .findByIdAndOrganizationIdForUpdate(grantId, tenant.organizationId())
                .orElseThrow();

        Money reversible = Money.of(grant.getRemainingAmount(), grant.getCurrency());
        if (reversible.isZero()) {
            throw new CreditsException(
                    CreditsErrorCode.REVERSAL_LIMIT_EXCEEDED,
                    "Credit grant has zero remaining unused balance available to reverse."
            );
        }

        Money revMoney = request.reversalAmount() != null
                ? ledgerCalculator.requireStrictlyPositiveAmount(request.reversalAmount(), grant.getCurrency())
                : reversible;
        if (revMoney.compareTo(reversible) > 0) {
            throw new CreditsException(
                    CreditsErrorCode.REVERSAL_LIMIT_EXCEEDED,
                    "Requested grant reversal (" + revMoney + ") exceeds remaining grant balance (" + reversible + ")."
            );
        }

        Money walletDelta = ledgerCalculator.walletDeltaForReversal(
                revMoney, CreditReversalTargetType.CREDIT_GRANT, null);
        Money newBalance = Money.of(account.getAvailableBalanceAmount(), account.getCurrency()).add(walletDelta);
        if (newBalance.isNegative()) {
            throw new CreditsException(
                    CreditsErrorCode.INSUFFICIENT_CREDIT_BALANCE,
                    "Reversal cannot drop credit account balance below zero."
            );
        }

        Instant now = clockProvider.now();
        grant.reverseUnused(revMoney.amount(), now);
        account.applyReversal(walletDelta.amount(), now);
        grantRepository.saveAndFlush(grant);
        accountRepository.saveAndFlush(account);

        UUID revId = UuidV7Generator.next();
        UUID ledgerId = UuidV7Generator.next();
        ledgerRepository.saveAndFlush(new CreditLedgerEntryEntity(
                ledgerId,
                tenant.organizationId(),
                account.getCustomerId(),
                account.getId(),
                CreditLedgerTransactionType.CREDIT_REVERSED,
                revMoney.amount(),
                walletDelta.amount(),
                newBalance.amount(),
                account.getCurrency(),
                "CREDIT_GRANT_REVERSAL",
                revId,
                null,
                idempotencyKey != null ? "REV_G:" + idempotencyKey : null,
                request.reason().trim(),
                tenant.actorUserId(),
                tenant.actorEmail(),
                now,
                Map.of("targetGrantId", grant.getId().toString()),
                now
        ));

        CreditReversalEntity reversal = new CreditReversalEntity(
                revId, tenant.organizationId(), account.getCustomerId(), account.getId(),
                CreditReversalTargetType.CREDIT_GRANT, grant.getId(), revMoney.amount(),
                account.getCurrency(), ledgerId, request.reason().trim(),
                tenant.actorUserId(), tenant.actorEmail(), idempotencyKey, now, now
        );
        reversalRepository.saveAndFlush(reversal);
        publishReversalSignals(reversal, clientIp, tenant.actorRole());
        return CreditsMapper.toReversalResponse(reversal);
    }

    @Transactional
    public CreditReversalResponse reverseApplication(
            String orgHeader,
            UUID applicationId,
            String idempotencyKey,
            ReverseCreditOperationRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        return commandIdempotencyApi.execute(
                "REVERSE_APP:" + applicationId,
                tenant.organizationId(),
                idempotencyKey,
                request,
                201,
                CreditReversalResponse.class,
                properties.idempotencyTtl(),
                () -> doReverseApplication(tenant, applicationId, sanitizeKey(idempotencyKey), request, clientIp)
        ).response();
    }

    private CreditReversalResponse doReverseApplication(
            CreditsOrganizationContextResolver.AuthorizedTenant tenant,
            UUID applicationId,
            String idempotencyKey,
            ReverseCreditOperationRequest request,
            String clientIp
    ) {
        CreditApplicationEntity appLookup = applicationRepository.findById(applicationId)
                .filter(a -> a.getOrganizationId().equals(tenant.organizationId()))
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.CREDIT_APPLICATION_NOT_FOUND,
                        "Credit application not found."
                ));

        // Strict lock hierarchy: InvoiceCreditSummary -> CreditAccount -> CreditGrant -> CreditApplication
        InvoiceCreditSummaryEntity summary = summaryRepository
                .findByInvoiceIdAndOrganizationIdForUpdate(appLookup.getInvoiceId(), tenant.organizationId())
                .orElseThrow();
        CreditAccountEntity account = accountRepository
                .findByIdAndOrganizationIdForUpdate(appLookup.getCreditAccountId(), tenant.organizationId())
                .orElseThrow();
        accountStateMachine.assertCanAcceptTransaction(account.getStatus(), false);

        CreditApplicationEntity app = applicationRepository
                .findByIdAndOrganizationIdForUpdate(applicationId, tenant.organizationId())
                .orElseThrow();

        Money reversible = Money.of(app.reversibleRemainingAmount(), app.getCurrency());
        if (reversible.isZero()) {
            throw new CreditsException(
                    CreditsErrorCode.REVERSAL_LIMIT_EXCEEDED,
                    "Credit application has already been completely reversed."
            );
        }

        Money revMoney = request.reversalAmount() != null
                ? ledgerCalculator.requireStrictlyPositiveAmount(request.reversalAmount(), app.getCurrency())
                : reversible;
        if (revMoney.compareTo(reversible) > 0) {
            throw new CreditsException(
                    CreditsErrorCode.REVERSAL_LIMIT_EXCEEDED,
                    "Requested reversal (" + revMoney + ") exceeds reversible amount (" + reversible + ")."
            );
        }

        Instant now = clockProvider.now();
        List<CreditApplicationAllocationEntity> allocations =
                allocationRepository.findByCreditApplicationIdForUpdate(app.getId());
        BigDecimal remToRestore = revMoney.amount();
        for (int i = allocations.size() - 1; i >= 0 && remToRestore.compareTo(BigDecimal.ZERO) > 0; i--) {
            CreditApplicationAllocationEntity alloc = allocations.get(i);
            BigDecimal sliceRem = alloc.reversibleRemaining();
            if (sliceRem.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            BigDecimal take = sliceRem.min(remToRestore);
            CreditGrantEntity grant = grantRepository
                    .findByIdAndOrganizationIdForUpdate(alloc.getCreditGrantId(), tenant.organizationId())
                    .orElseThrow();
            grant.restoreFromReversedApplication(take, now);
            grantRepository.save(grant);
            alloc.reverse(take);
            allocationRepository.save(alloc);
            remToRestore = remToRestore.subtract(take);
        }

        Money walletDelta = ledgerCalculator.walletDeltaForReversal(
                revMoney, CreditReversalTargetType.CREDIT_APPLICATION, null);
        Money newBalance = Money.of(account.getAvailableBalanceAmount(), account.getCurrency()).add(walletDelta);

        app.recordReversal(revMoney.amount(), now);
        account.applyReversal(walletDelta.amount(), now);
        summary.reverseCreditApplication(revMoney.amount(), now);
        applicationRepository.saveAndFlush(app);
        accountRepository.saveAndFlush(account);
        summaryRepository.saveAndFlush(summary);

        UUID revId = UuidV7Generator.next();
        UUID ledgerId = UuidV7Generator.next();
        ledgerRepository.saveAndFlush(new CreditLedgerEntryEntity(
                ledgerId,
                tenant.organizationId(),
                account.getCustomerId(),
                account.getId(),
                CreditLedgerTransactionType.CREDIT_REVERSED,
                revMoney.amount(),
                walletDelta.amount(),
                newBalance.amount(),
                account.getCurrency(),
                "CREDIT_APPLICATION_REVERSAL",
                revId,
                app.getLedgerEntryId(),
                idempotencyKey != null ? "REV_APP:" + idempotencyKey : null,
                request.reason().trim(),
                tenant.actorUserId(),
                tenant.actorEmail(),
                now,
                Map.of("targetApplicationId", app.getId().toString(), "invoiceId", app.getInvoiceId().toString()),
                now
        ));

        CreditReversalEntity reversal = new CreditReversalEntity(
                revId, tenant.organizationId(), account.getCustomerId(), account.getId(),
                CreditReversalTargetType.CREDIT_APPLICATION, app.getId(), revMoney.amount(),
                account.getCurrency(), ledgerId, request.reason().trim(),
                tenant.actorUserId(), tenant.actorEmail(), idempotencyKey, now, now
        );
        reversalRepository.saveAndFlush(reversal);
        publishReversalSignals(reversal, clientIp, tenant.actorRole());
        return CreditsMapper.toReversalResponse(reversal);
    }

    @Transactional
    public CreditReversalResponse reverseCreditNote(
            String orgHeader,
            UUID creditNoteId,
            String idempotencyKey,
            ReverseCreditOperationRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        return commandIdempotencyApi.execute(
                "REVERSE_CN:" + creditNoteId,
                tenant.organizationId(),
                idempotencyKey,
                request,
                201,
                CreditReversalResponse.class,
                properties.idempotencyTtl(),
                () -> doReverseCreditNote(tenant, creditNoteId, sanitizeKey(idempotencyKey), request, clientIp)
        ).response();
    }

    private CreditReversalResponse doReverseCreditNote(
            CreditsOrganizationContextResolver.AuthorizedTenant tenant,
            UUID creditNoteId,
            String idempotencyKey,
            ReverseCreditOperationRequest request,
            String clientIp
    ) {
        CreditNoteEntity cn = creditNoteRepository.findByIdAndOrganizationId(creditNoteId, tenant.organizationId())
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.CREDIT_NOTE_NOT_FOUND,
                        "Credit note not found."
                ));
        creditNoteStateMachine.assertFinalizedForSettlementOrReversal(cn.getStatus());

        if (refundRepository.existsByCreditNoteId(cn.getId())) {
            throw new CreditsException(
                    CreditsErrorCode.REVERSAL_LIMIT_EXCEEDED,
                    "Credit note already has a refund record and cannot be reversed."
            );
        }

        // Strict lock hierarchy: InvoiceCreditSummary -> CreditAccount -> CreditGrant
        InvoiceCreditSummaryEntity summary = summaryRepository
                .findByInvoiceIdAndOrganizationIdForUpdate(cn.getInvoiceId(), tenant.organizationId())
                .orElseThrow();
        CreditAccountEntity account = accountRepository
                .findByOrgAndCustomerAndCurrencyForUpdate(tenant.organizationId(), cn.getCustomerId(), cn.getCurrency())
                .orElseThrow();

        BigDecimal alreadyReversed = reversalRepository.sumReversedAmountForTarget(
                tenant.organizationId(), CreditReversalTargetType.CREDIT_NOTE, cn.getId());
        Money reversible = Money.of(cn.getTotalAmount().subtract(alreadyReversed), cn.getCurrency());
        if (reversible.isZero() || reversible.isNegative()) {
            throw new CreditsException(
                    CreditsErrorCode.REVERSAL_LIMIT_EXCEEDED,
                    "Finalized credit note has already been fully reversed."
            );
        }

        Money revMoney = request.reversalAmount() != null
                ? ledgerCalculator.requireStrictlyPositiveAmount(request.reversalAmount(), cn.getCurrency())
                : reversible;
        if (revMoney.compareTo(reversible) > 0) {
            throw new CreditsException(
                    CreditsErrorCode.REVERSAL_LIMIT_EXCEEDED,
                    "Requested credit note reversal (" + revMoney + ") exceeds reversible amount (" + reversible + ")."
            );
        }

        Instant now = clockProvider.now();
        Money walletDelta = ledgerCalculator.walletDeltaForReversal(
                revMoney, CreditReversalTargetType.CREDIT_NOTE, cn.getSettlementType());
        Money newBalance = Money.of(account.getAvailableBalanceAmount(), account.getCurrency()).add(walletDelta);
        if (newBalance.isNegative()) {
            throw new CreditsException(
                    CreditsErrorCode.INSUFFICIENT_CREDIT_BALANCE,
                    "Credit granted by credit note has already been consumed or expired; insufficient balance to reverse."
            );
        }

        if (cn.getSettlementType() == CreditNoteSettlementType.GRANT_TO_CREDIT_ACCOUNT && cn.getCreditGrantId() != null) {
            CreditGrantEntity granted = grantRepository
                    .findByIdAndOrganizationIdForUpdate(cn.getCreditGrantId(), tenant.organizationId())
                    .orElseThrow();
            if (granted.getRemainingAmount().compareTo(revMoney.amount()) < 0) {
                throw new CreditsException(
                        CreditsErrorCode.REVERSAL_LIMIT_EXCEEDED,
                        "Remaining balance on credit grant from credit note is smaller than requested reversal."
                );
            }
            granted.reverseUnused(revMoney.amount(), now);
            grantRepository.saveAndFlush(granted);
        }

        BigDecimal revSub;
        BigDecimal revTax;
        if (revMoney.amount().compareTo(cn.getTotalAmount()) == 0) {
            revSub = cn.getSubtotalAmount();
            revTax = cn.getTaxAmount();
        } else {
            BigDecimal subRatio = cn.getSubtotalAmount().divide(cn.getTotalAmount(), Money.INTERMEDIATE_CONTEXT);
            revSub = Money.of(revMoney.amount().multiply(subRatio, Money.INTERMEDIATE_CONTEXT), cn.getCurrency())
                    .amount()
                    .min(summary.getCreditNoteSubtotal());
            revTax = revMoney.amount().subtract(revSub).min(summary.getCreditNoteTax());
            revSub = revMoney.amount().subtract(revTax);
        }

        summary.reverseFinalizedCreditNote(revSub, revTax, revMoney.amount(), cn.getSettlementType(), now);
        summaryRepository.saveAndFlush(summary);

        if (!walletDelta.isZero()) {
            account.applyReversal(walletDelta.amount(), now);
            accountRepository.saveAndFlush(account);
        }

        UUID revId = UuidV7Generator.next();
        UUID ledgerId = UuidV7Generator.next();
        ledgerRepository.saveAndFlush(new CreditLedgerEntryEntity(
                ledgerId,
                tenant.organizationId(),
                cn.getCustomerId(),
                account.getId(),
                CreditLedgerTransactionType.CREDIT_REVERSED,
                revMoney.amount(),
                walletDelta.amount(),
                account.getAvailableBalanceAmount(),
                cn.getCurrency(),
                "CREDIT_NOTE_REVERSAL",
                revId,
                cn.getLedgerEntryId(),
                idempotencyKey != null ? "REV_CN:" + idempotencyKey : null,
                "Compensating reversal of credit note " + cn.getCreditNoteNumber() + ": " + request.reason().trim(),
                tenant.actorUserId(),
                tenant.actorEmail(),
                now,
                Map.of("targetCreditNoteId", cn.getId().toString(), "creditNoteNumber", cn.getCreditNoteNumber()),
                now
        ));

        // Finalized credit note row in credit_notes stays physically UNTOUCHED (PostgreSQL trigger safe!)
        CreditReversalEntity reversal = new CreditReversalEntity(
                revId, tenant.organizationId(), cn.getCustomerId(), account.getId(),
                CreditReversalTargetType.CREDIT_NOTE, cn.getId(), revMoney.amount(),
                cn.getCurrency(), ledgerId, request.reason().trim(),
                tenant.actorUserId(), tenant.actorEmail(), idempotencyKey, now, now
        );
        reversalRepository.saveAndFlush(reversal);
        publishReversalSignals(reversal, clientIp, tenant.actorRole());
        return CreditsMapper.toReversalResponse(reversal);
    }

    @Transactional
    public RefundRecordResponse createRefundRecord(
            String orgHeader,
            UUID creditNoteId,
            String idempotencyKey,
            CreateRefundRecordRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        return commandIdempotencyApi.execute(
                "REFUND_RECORD:" + creditNoteId,
                tenant.organizationId(),
                idempotencyKey,
                request,
                201,
                RefundRecordResponse.class,
                properties.idempotencyTtl(),
                () -> doCreateRefundRecord(tenant, creditNoteId, sanitizeKey(idempotencyKey), request, clientIp)
        ).response();
    }

    private RefundRecordResponse doCreateRefundRecord(
            CreditsOrganizationContextResolver.AuthorizedTenant tenant,
            UUID creditNoteId,
            String idempotencyKey,
            CreateRefundRecordRequest request,
            String clientIp
    ) {
        CreditNoteEntity cn = creditNoteRepository.findByIdAndOrganizationId(creditNoteId, tenant.organizationId())
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.CREDIT_NOTE_NOT_FOUND,
                        "Credit note not found."
                ));
        creditNoteStateMachine.assertFinalizedForSettlementOrReversal(cn.getStatus());

        if (cn.getSettlementType() != CreditNoteSettlementType.REFUND_ELIGIBLE) {
            throw new CreditsException(
                    CreditsErrorCode.REFUND_NOT_ELIGIBLE,
                    "Only REFUND_ELIGIBLE finalized credit notes can generate refund records (type=" + cn.getSettlementType() + ")."
            );
        }
        if (refundRepository.existsByCreditNoteId(cn.getId())) {
            throw new CreditsException(
                    CreditsErrorCode.REVERSAL_LIMIT_EXCEEDED,
                    "A refund record already exists for credit note " + cn.getCreditNoteNumber()
            );
        }
        BigDecimal reversedAmt = reversalRepository.sumReversedAmountForTarget(
                tenant.organizationId(), CreditReversalTargetType.CREDIT_NOTE, cn.getId());
        if (reversedAmt.compareTo(BigDecimal.ZERO) > 0) {
            throw new CreditsException(
                    CreditsErrorCode.REFUND_NOT_ELIGIBLE,
                    "Reversed credit note is no longer eligible for refund recording."
            );
        }

        Instant now = clockProvider.now();
        CreditAccountEntity account = accountRepository
                .findByOrgAndCustomerAndCurrencyForUpdate(tenant.organizationId(), cn.getCustomerId(), cn.getCurrency())
                .orElseThrow();

        UUID refundId = UuidV7Generator.next();
        UUID ledgerId = UuidV7Generator.next();
        ledgerRepository.saveAndFlush(new CreditLedgerEntryEntity(
                ledgerId,
                tenant.organizationId(),
                cn.getCustomerId(),
                account.getId(),
                CreditLedgerTransactionType.CREDIT_REFUNDED,
                cn.getTotalAmount(),
                BigDecimal.ZERO.setScale(cn.getCurrency().minorUnitScale()),
                account.getAvailableBalanceAmount(),
                cn.getCurrency(),
                "REFUND_RECORD",
                refundId,
                cn.getLedgerEntryId(),
                idempotencyKey != null ? "REFUND:" + idempotencyKey : null,
                "Recorded external refund obligation for " + cn.getCreditNoteNumber() + ": " + request.reason().trim(),
                tenant.actorUserId(),
                tenant.actorEmail(),
                now,
                Map.of("creditNoteId", cn.getId().toString(), "creditNoteNumber", cn.getCreditNoteNumber()),
                now
        ));

        RefundRecordEntity record = new RefundRecordEntity(
                refundId, tenant.organizationId(), cn.getCustomerId(), cn.getInvoiceId(),
                cn.getId(), cn.getCurrency(), cn.getTotalAmount(), ledgerId,
                request.reason().trim(), tenant.actorUserId(), tenant.actorEmail(),
                idempotencyKey, now
        );
        refundRepository.saveAndFlush(record);

        outboxWriter.enqueue(new OutboxCommand(
                "REFUND_RECORD",
                refundId,
                "refund.recorded",
                Map.of(
                        "refundRecordId", refundId.toString(),
                        "creditNoteId", cn.getId().toString(),
                        "invoiceId", cn.getInvoiceId().toString(),
                        "refundAmount", cn.getTotalAmount(),
                        "currency", cn.getCurrency().name()
                )
        ));
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "REFUND_RECORDED", "REFUND_RECORD", refundId,
                Map.of("creditNoteId", cn.getId().toString(), "amount", cn.getTotalAmount().toPlainString()),
                clientIp
        ));
        return CreditsMapper.toRefundResponse(record);
    }

    private void publishReversalSignals(CreditReversalEntity reversal, String clientIp, String actorRole) {
        eventPublisher.publishEvent(new CreditReversedEvent(
                reversal.getId(), reversal.getOrganizationId(), reversal.getCustomerId(),
                reversal.getTargetType(), reversal.getTargetId(), reversal.getCurrency(),
                reversal.getReversalAmount(), reversal.getReversedAt()
        ));
        outboxWriter.enqueue(new OutboxCommand(
                "CREDIT_REVERSAL",
                reversal.getId(),
                "credit.reversed",
                Map.of(
                        "reversalId", reversal.getId().toString(),
                        "targetType", reversal.getTargetType().name(),
                        "targetId", reversal.getTargetId().toString(),
                        "reversalAmount", reversal.getReversalAmount(),
                        "currency", reversal.getCurrency().name()
                )
        ));
        auditRecorder.record(new AuditEventCommand(
                reversal.getActorUserId(), actorRole, reversal.getOrganizationId(),
                "CREDIT_REVERSED", "CREDIT_REVERSAL", reversal.getId(),
                Map.of("targetType", reversal.getTargetType().name(), "targetId", reversal.getTargetId().toString()),
                clientIp
        ));
        metrics.recordReversed();
    }

    private String sanitizeKey(String idempotencyKey) {
        return (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey.trim();
    }
}
