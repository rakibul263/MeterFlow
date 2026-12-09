package com.meterflow.credits.application;

import com.meterflow.credits.api.ApplyCreditToInvoiceRequest;
import com.meterflow.credits.api.CreditAccountResponse;
import com.meterflow.credits.api.CreditApplicationResponse;
import com.meterflow.credits.api.CreditAppliedToInvoiceEvent;
import com.meterflow.credits.api.CreditLedgerTransactionType;
import com.meterflow.credits.api.CreditNoteResponse;
import com.meterflow.credits.api.CreditQueryApi;
import com.meterflow.credits.api.InvoiceCreditSummaryResponse;
import com.meterflow.credits.api.InvoiceCreditsResponse;
import com.meterflow.credits.domain.CreditAccountStateMachine;
import com.meterflow.credits.domain.CreditLedgerCalculator;
import com.meterflow.credits.domain.CreditsErrorCode;
import com.meterflow.credits.domain.CreditsException;
import com.meterflow.credits.domain.FefoGrantAllocator;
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
import com.meterflow.credits.infrastructure.persistence.CreditNoteLineJpaRepository;
import com.meterflow.credits.infrastructure.persistence.InvoiceCreditSummaryEntity;
import com.meterflow.credits.infrastructure.persistence.InvoiceCreditSummaryJpaRepository;
import com.meterflow.credits.infrastructure.persistence.JdbcCreditsLockHelper;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.invoicing.api.InvoiceQueryApi;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.invoicing.api.InvoiceStatus;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Atomically applies available non-expired FEFO customer credit against FINALIZED invoices
 * without altering immutable finalized invoice rows, and implements {@link CreditQueryApi}.
 */
@Service
public class CreditApplicationService implements CreditQueryApi {

    private final InvoiceQueryApi invoiceQueryApi;
    private final CreditAccountJpaRepository accountRepository;
    private final CreditGrantJpaRepository grantRepository;
    private final CreditLedgerEntryJpaRepository ledgerRepository;
    private final InvoiceCreditSummaryJpaRepository summaryRepository;
    private final CreditApplicationJpaRepository applicationRepository;
    private final CreditApplicationAllocationJpaRepository allocationRepository;
    private final CreditNoteJpaRepository creditNoteRepository;
    private final CreditNoteLineJpaRepository creditNoteLineRepository;
    private final JdbcCreditsLockHelper lockHelper;
    private final CreditAccountStateMachine accountStateMachine;
    private final CreditLedgerCalculator ledgerCalculator;
    private final FefoGrantAllocator fefoAllocator;
    private final SingleGrantExpirationExecutor singleExpirationExecutor;
    private final CreditsOrganizationContextResolver contextResolver;
    private final CommandIdempotencyApi commandIdempotencyApi;
    private final AuditRecorder auditRecorder;
    private final OutboxWriter outboxWriter;
    private final ApplicationEventPublisher eventPublisher;
    private final ClockProvider clockProvider;
    private final CreditMetrics metrics;
    private final MeterFlowCreditsProperties properties;

    public CreditApplicationService(
            InvoiceQueryApi invoiceQueryApi,
            CreditAccountJpaRepository accountRepository,
            CreditGrantJpaRepository grantRepository,
            CreditLedgerEntryJpaRepository ledgerRepository,
            InvoiceCreditSummaryJpaRepository summaryRepository,
            CreditApplicationJpaRepository applicationRepository,
            CreditApplicationAllocationJpaRepository allocationRepository,
            CreditNoteJpaRepository creditNoteRepository,
            CreditNoteLineJpaRepository creditNoteLineRepository,
            JdbcCreditsLockHelper lockHelper,
            CreditAccountStateMachine accountStateMachine,
            CreditLedgerCalculator ledgerCalculator,
            FefoGrantAllocator fefoAllocator,
            SingleGrantExpirationExecutor singleExpirationExecutor,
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
        this.accountRepository = accountRepository;
        this.grantRepository = grantRepository;
        this.ledgerRepository = ledgerRepository;
        this.summaryRepository = summaryRepository;
        this.applicationRepository = applicationRepository;
        this.allocationRepository = allocationRepository;
        this.creditNoteRepository = creditNoteRepository;
        this.creditNoteLineRepository = creditNoteLineRepository;
        this.lockHelper = lockHelper;
        this.accountStateMachine = accountStateMachine;
        this.ledgerCalculator = ledgerCalculator;
        this.fefoAllocator = fefoAllocator;
        this.singleExpirationExecutor = singleExpirationExecutor;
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
    public CreditApplicationResponse applyCreditToInvoice(
            String orgHeader,
            UUID invoiceId,
            String idempotencyKey,
            ApplyCreditToInvoiceRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        ApplyCreditToInvoiceRequest safeReq = request != null
                ? request
                : new ApplyCreditToInvoiceRequest(null, "Apply available prepaid credit");

        return commandIdempotencyApi.execute(
                "INVOICE_CREDIT_APPLY:" + invoiceId,
                tenant.organizationId(),
                idempotencyKey,
                safeReq,
                201,
                CreditApplicationResponse.class,
                properties.idempotencyTtl(),
                () -> {
                    try {
                        return doApplyCredit(tenant, invoiceId, sanitizeKey(idempotencyKey), safeReq, clientIp);
                    } catch (RuntimeException ex) {
                        metrics.recordApplicationFailure();
                        throw ex;
                    }
                }
        ).response();
    }

    private CreditApplicationResponse doApplyCredit(
            CreditsOrganizationContextResolver.AuthorizedTenant tenant,
            UUID invoiceId,
            String idempotencyKey,
            ApplyCreditToInvoiceRequest request,
            String clientIp
    ) {
        InvoiceResponse invoice = invoiceQueryApi.findInvoice(tenant.organizationId(), invoiceId)
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.INVOICE_NOT_ELIGIBLE_FOR_CREDIT,
                        "Invoice not found in organization."
                ));
        if (invoice.status() != InvoiceStatus.FINALIZED) {
            throw new CreditsException(
                    CreditsErrorCode.INVOICE_NOT_ELIGIBLE_FOR_CREDIT,
                    "Credit can only be applied to FINALIZED invoices (status=" + invoice.status() + ")."
            );
        }

        // Strict deadlock-free lock hierarchy: InvoiceCreditSummary -> CreditAccount -> CreditGrant
        lockHelper.ensureInvoiceSummaryExists(invoice);
        InvoiceCreditSummaryEntity summary = summaryRepository
                .findByInvoiceIdAndOrganizationIdForUpdate(invoice.id(), tenant.organizationId())
                .orElseThrow();

        CreditAccountEntity account = accountRepository
                .findByOrgAndCustomerAndCurrencyForUpdate(tenant.organizationId(), invoice.customerId(), invoice.currency())
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.INSUFFICIENT_CREDIT_BALANCE,
                        "Customer holds no credit account in " + invoice.currency() + "."
                ));
        accountStateMachine.assertCanAcceptTransaction(account.getStatus(), false);

        Instant now = clockProvider.now();
        // Expire any already-past-due grants before FEFO calculation so expired credits can never be spent
        for (CreditGrantEntity g : grantRepository.findActiveGrantsForFefoUpdate(account.getId())) {
            singleExpirationExecutor.expireAlreadyLockedGrant(account, g, now);
        }

        Money remainingOutstanding = Money.of(summary.remainingOutstandingAmount(), invoice.currency());
        if (remainingOutstanding.isZero() || remainingOutstanding.isNegative()) {
            throw new CreditsException(
                    CreditsErrorCode.EXCEEDS_INVOICE_OUTSTANDING,
                    "Invoice already has zero remaining outstanding payable balance."
            );
        }

        Money availableBalance = Money.of(account.getAvailableBalanceAmount(), account.getCurrency());
        if (availableBalance.isZero() || availableBalance.isNegative()) {
            throw new CreditsException(
                    CreditsErrorCode.INSUFFICIENT_CREDIT_BALANCE,
                    "Customer has zero non-expired available credit balance in " + invoice.currency() + "."
            );
        }

        Money targetAmount;
        if (request.requestedAmount() != null) {
            targetAmount = ledgerCalculator.requireStrictlyPositiveAmount(request.requestedAmount(), invoice.currency());
            if (targetAmount.compareTo(remainingOutstanding) > 0) {
                throw new CreditsException(
                        CreditsErrorCode.EXCEEDS_INVOICE_OUTSTANDING,
                        "Requested credit application (" + targetAmount + ") exceeds remaining invoice outstanding ("
                                + remainingOutstanding + ")."
                );
            }
            if (targetAmount.compareTo(availableBalance) > 0) {
                throw new CreditsException(
                        CreditsErrorCode.INSUFFICIENT_CREDIT_BALANCE,
                        "Requested credit application (" + targetAmount + ") exceeds available credit balance ("
                                + availableBalance + ")."
                );
            }
        } else {
            targetAmount = availableBalance.compareTo(remainingOutstanding) >= 0
                    ? remainingOutstanding
                    : availableBalance;
        }

        List<CreditGrantEntity> eligibleGrants = grantRepository.findActiveGrantsForFefoUpdate(account.getId());
        var allocationPlan = fefoAllocator.allocate(
                invoice.currency(),
                targetAmount,
                eligibleGrants.stream()
                        .map(g -> new FefoGrantAllocator.EligibleGrant(
                                g.getId(), g.getCurrency(),
                                Money.of(g.getRemainingAmount(), g.getCurrency()),
                                g.getExpiresAt(), g.getCreatedAt(), g.getStatus()))
                        .toList(),
                now
        );

        Map<UUID, CreditGrantEntity> grantsById = new HashMap<>();
        for (CreditGrantEntity g : eligibleGrants) {
            grantsById.put(g.getId(), g);
        }

        Money walletDelta = ledgerCalculator.walletDeltaForApplication(targetAmount);
        Money newAccountBalance = availableBalance.add(walletDelta);

        UUID applicationId = UuidV7Generator.next();
        UUID ledgerId = UuidV7Generator.next();

        account.applyCreditUsage(targetAmount.amount(), now);
        accountRepository.saveAndFlush(account);

        ledgerRepository.saveAndFlush(new CreditLedgerEntryEntity(
                ledgerId,
                tenant.organizationId(),
                invoice.customerId(),
                account.getId(),
                CreditLedgerTransactionType.CREDIT_APPLIED,
                targetAmount.amount(),
                walletDelta.amount(),
                newAccountBalance.amount(),
                invoice.currency(),
                "INVOICE_CREDIT_APPLICATION",
                applicationId,
                null,
                idempotencyKey != null ? "APP:" + idempotencyKey : null,
                request.reason() != null && !request.reason().isBlank()
                        ? request.reason().trim()
                        : "Applied credit to invoice " + invoice.invoiceNumber(),
                tenant.actorUserId(),
                tenant.actorEmail(),
                now,
                Map.of(
                        "invoiceId", invoice.id().toString(),
                        "invoiceNumber", invoice.invoiceNumber() != null ? invoice.invoiceNumber() : "",
                        "sliceCount", allocationPlan.slices().size()
                ),
                now
        ));

        CreditApplicationEntity app = new CreditApplicationEntity(
                applicationId,
                tenant.organizationId(),
                invoice.customerId(),
                account.getId(),
                invoice.id(),
                invoice.currency(),
                targetAmount.amount(),
                ledgerId,
                idempotencyKey,
                request.reason() != null ? request.reason().trim() : null,
                tenant.actorUserId(),
                tenant.actorEmail(),
                now,
                now
        );
        applicationRepository.saveAndFlush(app);

        for (FefoGrantAllocator.AllocatedSlice slice : allocationPlan.slices()) {
            CreditGrantEntity grant = grantsById.get(slice.grantId());
            grant.consume(slice.allocatedAmount().amount(), now);
            grantRepository.save(grant);
            allocationRepository.save(new CreditApplicationAllocationEntity(
                    UuidV7Generator.next(),
                    applicationId,
                    grant.getId(),
                    slice.allocatedAmount().amount(),
                    invoice.currency(),
                    now
            ));
        }

        summary.addCreditApplication(targetAmount.amount(), now);
        summaryRepository.saveAndFlush(summary);

        BigDecimal postOutstanding = summary.remainingOutstandingAmount();
        eventPublisher.publishEvent(new CreditAppliedToInvoiceEvent(
                applicationId, account.getId(), tenant.organizationId(), invoice.customerId(),
                invoice.id(), invoice.currency(), targetAmount.amount(), postOutstanding, now));
        outboxWriter.enqueue(new OutboxCommand(
                "INVOICE",
                invoice.id(),
                "credit.applied",
                Map.of(
                        "applicationId", applicationId.toString(),
                        "invoiceId", invoice.id().toString(),
                        "organizationId", tenant.organizationId().toString(),
                        "customerId", invoice.customerId().toString(),
                        "currency", invoice.currency().name(),
                        "appliedAmount", targetAmount.amount(),
                        "remainingOutstanding", postOutstanding
                )
        ));
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "CREDIT_APPLIED_TO_INVOICE", "CREDIT_APPLICATION", applicationId,
                Map.of("invoiceId", invoice.id().toString(), "appliedAmount", targetAmount.amount().toPlainString()),
                clientIp
        ));
        metrics.recordApplied();

        return CreditsMapper.toApplicationResponse(app, postOutstanding);
    }

    @Transactional(readOnly = true)
    public InvoiceCreditsResponse getInvoiceCredits(String orgHeader, UUID invoiceId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        InvoiceResponse invoice = invoiceQueryApi.findInvoice(tenant.organizationId(), invoiceId)
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.INVOICE_NOT_ELIGIBLE_FOR_CREDIT,
                        "Invoice not found."
                ));

        InvoiceCreditSummaryResponse summary = summaryRepository
                .findByInvoiceIdAndOrganizationId(invoiceId, tenant.organizationId())
                .map(CreditsMapper::toInvoiceSummaryResponse)
                .orElseGet(() -> new InvoiceCreditSummaryResponse(
                        invoice.id(), invoice.organizationId(), invoice.customerId(), invoice.currency(),
                        invoice.subtotalAmount(), invoice.taxTotalAmount(), invoice.grandTotalAmount(),
                        BigDecimal.ZERO.setScale(invoice.currency().minorUnitScale()),
                        BigDecimal.ZERO.setScale(invoice.currency().minorUnitScale()),
                        BigDecimal.ZERO.setScale(invoice.currency().minorUnitScale()),
                        BigDecimal.ZERO.setScale(invoice.currency().minorUnitScale()),
                        BigDecimal.ZERO.setScale(invoice.currency().minorUnitScale()),
                        invoice.grandTotalAmount(), invoice.grandTotalAmount(), invoice.updatedAt()
                ));

        List<CreditApplicationResponse> apps = applicationRepository
                .findByOrganizationIdAndInvoiceIdOrderByCreatedAtDescIdDesc(tenant.organizationId(), invoiceId)
                .stream()
                .map(a -> CreditsMapper.toApplicationResponse(a, summary.remainingOutstandingAmount()))
                .toList();

        List<CreditNoteResponse> notes = creditNoteRepository
                .findByOrganizationIdAndInvoiceIdOrderByCreatedAtDescIdDesc(tenant.organizationId(), invoiceId)
                .stream()
                .map(n -> CreditsMapper.toCreditNoteResponse(n, creditNoteLineRepository.findByCreditNoteIdOrderByLineNumberAsc(n.getId())))
                .toList();

        return new InvoiceCreditsResponse(summary, apps, notes);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CreditAccountResponse> findCustomerCreditAccounts(UUID organizationId, UUID customerId) {
        return accountRepository.findByOrganizationIdAndCustomerIdOrderByCurrencyAsc(organizationId, customerId)
                .stream()
                .map(CreditsMapper::toAccountResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<InvoiceCreditSummaryResponse> findInvoiceCreditSummary(UUID organizationId, UUID invoiceId) {
        return summaryRepository.findByInvoiceIdAndOrganizationId(invoiceId, organizationId)
                .map(CreditsMapper::toInvoiceSummaryResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CreditNoteResponse> findCreditNote(UUID organizationId, UUID creditNoteId) {
        return creditNoteRepository.findByIdAndOrganizationId(creditNoteId, organizationId)
                .map(n -> CreditsMapper.toCreditNoteResponse(n, creditNoteLineRepository.findByCreditNoteIdOrderByLineNumberAsc(n.getId())));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BigDecimal> getRemainingInvoicePayable(UUID organizationId, UUID invoiceId) {
        Optional<InvoiceResponse> invOpt = invoiceQueryApi.findInvoice(organizationId, invoiceId);
        if (invOpt.isEmpty() || invOpt.get().status() != InvoiceStatus.FINALIZED) {
            return Optional.empty();
        }
        InvoiceResponse inv = invOpt.get();
        return Optional.of(summaryRepository.findByInvoiceIdAndOrganizationId(invoiceId, organizationId)
                .map(InvoiceCreditSummaryEntity::remainingOutstandingAmount)
                .orElse(inv.grandTotalAmount()));
    }

    private String sanitizeKey(String idempotencyKey) {
        return (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey.trim();
    }
}
