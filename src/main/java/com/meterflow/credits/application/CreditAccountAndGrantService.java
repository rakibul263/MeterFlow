package com.meterflow.credits.application;

import com.meterflow.credits.api.AdjustCreditBalanceRequest;
import com.meterflow.credits.api.CreateCreditGrantRequest;
import com.meterflow.credits.api.CreditAccountResponse;
import com.meterflow.credits.api.CreditAdjustmentDirection;
import com.meterflow.credits.api.CreditGrantCategory;
import com.meterflow.credits.api.CreditGrantResponse;
import com.meterflow.credits.api.CreditGrantSourceType;
import com.meterflow.credits.api.CreditGrantStatus;
import com.meterflow.credits.api.CreditLedgerEntryResponse;
import com.meterflow.credits.api.CreditLedgerTransactionType;
import com.meterflow.credits.api.CustomerCreditsSummaryResponse;
import com.meterflow.credits.api.ReconcileCreditAccountResponse;
import com.meterflow.credits.api.TransitionCreditAccountStatusRequest;
import com.meterflow.credits.api.CreditGrantedEvent;
import com.meterflow.credits.domain.CreditAccountStateMachine;
import com.meterflow.credits.domain.CreditBalanceBreakdown;
import com.meterflow.credits.domain.CreditLedgerCalculator;
import com.meterflow.credits.domain.CreditsErrorCode;
import com.meterflow.credits.domain.CreditsException;
import com.meterflow.credits.domain.FefoGrantAllocator;
import com.meterflow.credits.infrastructure.persistence.CreditAccountEntity;
import com.meterflow.credits.infrastructure.persistence.CreditAccountJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditGrantEntity;
import com.meterflow.credits.infrastructure.persistence.CreditGrantJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditLedgerEntryEntity;
import com.meterflow.credits.infrastructure.persistence.CreditLedgerEntryJpaRepository;
import com.meterflow.credits.infrastructure.persistence.JdbcCreditsLockHelper;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CommandIdempotencyApi;
import com.meterflow.shared.api.OutboxCommand;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Manages customer credit accounts, administrative grants, externally confirmed funding records,
 * balance adjustments, lifecycle status transitions, and full ledger reconciliation.
 */
@Service
public class CreditAccountAndGrantService {

    private final CreditAccountJpaRepository accountRepository;
    private final CreditGrantJpaRepository grantRepository;
    private final CreditLedgerEntryJpaRepository ledgerRepository;
    private final JdbcCreditsLockHelper lockHelper;
    private final CreditAccountStateMachine stateMachine;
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

    public CreditAccountAndGrantService(
            CreditAccountJpaRepository accountRepository,
            CreditGrantJpaRepository grantRepository,
            CreditLedgerEntryJpaRepository ledgerRepository,
            JdbcCreditsLockHelper lockHelper,
            CreditAccountStateMachine stateMachine,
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
        this.accountRepository = accountRepository;
        this.grantRepository = grantRepository;
        this.ledgerRepository = ledgerRepository;
        this.lockHelper = lockHelper;
        this.stateMachine = stateMachine;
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

    @Transactional(readOnly = true)
    public CustomerCreditsSummaryResponse getCustomerCredits(String orgHeader, UUID customerId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        List<CreditAccountResponse> accounts = accountRepository
                .findByOrganizationIdAndCustomerIdOrderByCurrencyAsc(tenant.organizationId(), customerId)
                .stream()
                .map(CreditsMapper::toAccountResponse)
                .toList();
        return new CustomerCreditsSummaryResponse(tenant.organizationId(), customerId, accounts);
    }

    @Transactional(readOnly = true)
    public PagedResponse<CreditLedgerEntryResponse> listCustomerLedger(
            String orgHeader,
            UUID customerId,
            CurrencyCode currency,
            CreditLedgerTransactionType transactionType,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<CreditLedgerEntryEntity> rows = ledgerRepository.searchCustomerLedger(
                tenant.organizationId(), customerId, currency, transactionType, pageable);
        return PagedResponse.from(rows.map(CreditsMapper::toLedgerResponse));
    }

    @Transactional(readOnly = true)
    public PagedResponse<CreditGrantResponse> listCustomerGrants(
            String orgHeader,
            UUID customerId,
            CurrencyCode currency,
            CreditGrantStatus status,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<CreditGrantEntity> rows = grantRepository.searchCustomerGrants(
                tenant.organizationId(), customerId, currency, status, pageable);
        return PagedResponse.from(rows.map(CreditsMapper::toGrantResponse));
    }

    @Transactional(readOnly = true)
    public CreditGrantResponse getGrant(String orgHeader, UUID grantId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        return grantRepository.findByIdAndOrganizationId(grantId, tenant.organizationId())
                .map(CreditsMapper::toGrantResponse)
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.CREDIT_GRANT_NOT_FOUND,
                        "Credit grant not found."
                ));
    }

    @Transactional
    public CreditGrantResponse grantOrFundCredit(
            String orgHeader,
            UUID customerId,
            String idempotencyKey,
            CreateCreditGrantRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);

        return commandIdempotencyApi.execute(
                "CREDIT_GRANT:" + customerId,
                tenant.organizationId(),
                idempotencyKey,
                request,
                201,
                CreditGrantResponse.class,
                properties.idempotencyTtl(),
                () -> doGrantOrFund(tenant, customerId, sanitizeKey(idempotencyKey), request, clientIp)
        ).response();
    }

    private CreditGrantResponse doGrantOrFund(
            CreditsOrganizationContextResolver.AuthorizedTenant tenant,
            UUID customerId,
            String idempotencyKey,
            CreateCreditGrantRequest request,
            String clientIp
    ) {
        Instant now = clockProvider.now();
        Money grantMoney = ledgerCalculator.requireStrictlyPositiveAmount(request.amount(), request.currency());

        boolean isPurchased = request.category() == CreditGrantCategory.PURCHASED;
        if (isPurchased && (!request.isFundingConfirmed()
                || request.externalFundingRef() == null
                || request.externalFundingRef().isBlank())) {
            throw new CreditsException(
                    CreditsErrorCode.UNVERIFIED_FUNDING_SOURCE,
                    "Purchased credit funding requires an authorized external funding confirmation and reference."
            );
        }

        if (request.expiresAt() != null && !request.expiresAt().isAfter(now)) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_EXPIRATION_TIMESTAMP,
                    "Credit expiration timestamp must be strictly in the future."
            );
        }

        CreditAccountEntity account = lockOrCreateAccount(tenant.organizationId(), customerId, request.currency());
        stateMachine.assertCanAcceptTransaction(account.getStatus(), false);

        CreditGrantSourceType sourceType = isPurchased
                ? CreditGrantSourceType.PURCHASED_FUNDING
                : CreditGrantSourceType.GRANT;
        CreditLedgerTransactionType txType = isPurchased
                ? CreditLedgerTransactionType.CREDIT_PURCHASED
                : CreditLedgerTransactionType.CREDIT_GRANTED;

        Money delta = isPurchased
                ? ledgerCalculator.walletDeltaForPurchase(grantMoney)
                : ledgerCalculator.walletDeltaForGrant(grantMoney);
        Money balanceAfter = Money.of(account.getAvailableBalanceAmount(), account.getCurrency()).add(delta);

        UUID grantId = UuidV7Generator.next();
        CreditGrantEntity grant = new CreditGrantEntity(
                grantId,
                tenant.organizationId(),
                customerId,
                account.getId(),
                sourceType,
                request.category(),
                request.currency(),
                grantMoney.amount(),
                request.expiresAt(),
                request.externalFundingRef(),
                request.isFundingConfirmed(),
                request.referenceId(),
                request.reason().trim(),
                tenant.actorUserId(),
                tenant.actorEmail(),
                idempotencyKey,
                now
        );
        grantRepository.saveAndFlush(grant);

        if (isPurchased) {
            account.applyPurchase(grantMoney.amount(), now);
            metrics.recordPurchased();
        } else {
            account.applyGrant(grantMoney.amount(), now);
            metrics.recordGranted();
        }
        accountRepository.saveAndFlush(account);

        UUID ledgerId = UuidV7Generator.next();
        ledgerRepository.saveAndFlush(new CreditLedgerEntryEntity(
                ledgerId,
                tenant.organizationId(),
                customerId,
                account.getId(),
                txType,
                grantMoney.amount(),
                delta.amount(),
                balanceAfter.amount(),
                request.currency(),
                "CREDIT_GRANT",
                grantId,
                null,
                idempotencyKey != null ? "GRANT:" + idempotencyKey : null,
                request.reason().trim(),
                tenant.actorUserId(),
                tenant.actorEmail(),
                now,
                Map.of(
                        "category", request.category().name(),
                        "sourceType", sourceType.name(),
                        "externalFundingRef", request.externalFundingRef() != null ? request.externalFundingRef() : "",
                        "expiresAt", request.expiresAt() != null ? request.expiresAt().toString() : "NONE"
                ),
                now
        ));

        eventPublisher.publishEvent(new CreditGrantedEvent(
                grantId, account.getId(), tenant.organizationId(), customerId,
                sourceType, request.category(), request.currency(), grantMoney.amount(), request.expiresAt(), now));
        outboxWriter.enqueue(new OutboxCommand(
                "CREDIT_ACCOUNT",
                account.getId(),
                isPurchased ? "credit.purchased" : "credit.granted",
                Map.of(
                        "grantId", grantId.toString(),
                        "creditAccountId", account.getId().toString(),
                        "organizationId", tenant.organizationId().toString(),
                        "customerId", customerId.toString(),
                        "currency", request.currency().name(),
                        "amount", grantMoney.amount()
                )
        ));
        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                isPurchased ? "CREDIT_PURCHASED" : "CREDIT_GRANTED",
                "CREDIT_GRANT", grantId,
                Map.of("customerId", customerId.toString(), "amount", grantMoney.amount().toPlainString(), "currency", request.currency().name()),
                clientIp
        ));

        return CreditsMapper.toGrantResponse(grant);
    }

    @Transactional
    public CreditAccountResponse adjustBalance(
            String orgHeader,
            UUID customerId,
            String idempotencyKey,
            AdjustCreditBalanceRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);

        return commandIdempotencyApi.execute(
                "CREDIT_ADJUST:" + customerId,
                tenant.organizationId(),
                idempotencyKey,
                request,
                200,
                CreditAccountResponse.class,
                properties.idempotencyTtl(),
                () -> doAdjustBalance(tenant, customerId, sanitizeKey(idempotencyKey), request, clientIp)
        ).response();
    }

    private CreditAccountResponse doAdjustBalance(
            CreditsOrganizationContextResolver.AuthorizedTenant tenant,
            UUID customerId,
            String idempotencyKey,
            AdjustCreditBalanceRequest request,
            String clientIp
    ) {
        Instant now = clockProvider.now();
        Money adjustMoney = ledgerCalculator.requireStrictlyPositiveAmount(request.amount(), request.currency());
        CreditAccountEntity account = lockOrCreateAccount(tenant.organizationId(), customerId, request.currency());
        stateMachine.assertCanAcceptTransaction(account.getStatus(), request.isAllowFrozenOverride());

        Money walletDelta = ledgerCalculator.walletDeltaForAdjustment(adjustMoney, request.direction());

        if (request.direction() == CreditAdjustmentDirection.INCREASE) {
            CreditGrantEntity adjGrant = new CreditGrantEntity(
                    UuidV7Generator.next(),
                    tenant.organizationId(),
                    customerId,
                    account.getId(),
                    CreditGrantSourceType.GRANT,
                    CreditGrantCategory.MANUAL_ADJUSTMENT,
                    request.currency(),
                    adjustMoney.amount(),
                    null,
                    null,
                    false,
                    request.referenceId(),
                    "Balance increase adjustment: " + request.reason().trim(),
                    tenant.actorUserId(),
                    tenant.actorEmail(),
                    idempotencyKey != null ? "ADJ_GRANT:" + idempotencyKey : null,
                    now
            );
            grantRepository.saveAndFlush(adjGrant);
        } else {
            List<CreditGrantEntity> activeGrants = grantRepository.findActiveGrantsForFefoUpdate(account.getId());
            for (CreditGrantEntity g : activeGrants) {
                singleExpirationExecutor.expireAlreadyLockedGrant(account, g, now);
            }
            List<CreditGrantEntity> spendable = grantRepository.findActiveGrantsForFefoUpdate(account.getId());
            var plan = fefoAllocator.allocate(
                    request.currency(),
                    adjustMoney,
                    spendable.stream()
                            .map(g -> new FefoGrantAllocator.EligibleGrant(
                                    g.getId(), g.getCurrency(),
                                    Money.of(g.getRemainingAmount(), g.getCurrency()),
                                    g.getExpiresAt(), g.getCreatedAt(), g.getStatus()))
                            .toList(),
                    now
            );
            Map<UUID, CreditGrantEntity> byId = new java.util.HashMap<>();
            for (CreditGrantEntity g : spendable) {
                byId.put(g.getId(), g);
            }
            for (FefoGrantAllocator.AllocatedSlice slice : plan.slices()) {
                CreditGrantEntity g = byId.get(slice.grantId());
                g.consume(slice.allocatedAmount().amount(), now);
                grantRepository.save(g);
            }
        }

        Money balanceAfter = Money.of(account.getAvailableBalanceAmount(), account.getCurrency()).add(walletDelta);
        if (balanceAfter.isNegative()) {
            throw new CreditsException(
                    CreditsErrorCode.INSUFFICIENT_CREDIT_BALANCE,
                    "Balance adjustment would leave account negative."
            );
        }

        account.applyAdjustment(walletDelta.amount(), now);
        accountRepository.saveAndFlush(account);

        ledgerRepository.saveAndFlush(new CreditLedgerEntryEntity(
                UuidV7Generator.next(),
                tenant.organizationId(),
                customerId,
                account.getId(),
                CreditLedgerTransactionType.CREDIT_ADJUSTED,
                adjustMoney.amount(),
                walletDelta.amount(),
                balanceAfter.amount(),
                request.currency(),
                "CREDIT_ADJUSTMENT",
                request.referenceId() != null ? request.referenceId() : account.getId(),
                null,
                idempotencyKey != null ? "ADJ:" + idempotencyKey : null,
                request.reason().trim(),
                tenant.actorUserId(),
                tenant.actorEmail(),
                now,
                Map.of("direction", request.direction().name()),
                now
        ));

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                "CREDIT_BALANCE_ADJUSTED", "CREDIT_ACCOUNT", account.getId(),
                Map.of("direction", request.direction().name(), "amount", adjustMoney.amount().toPlainString()),
                clientIp
        ));

        return CreditsMapper.toAccountResponse(account);
    }

    @Transactional
    public CreditAccountResponse transitionAccountStatus(
            String orgHeader,
            UUID customerId,
            String idempotencyKey,
            TransitionCreditAccountStatusRequest request,
            String clientIp
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);

        return commandIdempotencyApi.execute(
                "CREDIT_ACCOUNT_STATUS:" + customerId,
                tenant.organizationId(),
                idempotencyKey,
                request,
                200,
                CreditAccountResponse.class,
                properties.idempotencyTtl(),
                () -> {
                    Instant now = clockProvider.now();
                    CreditAccountEntity account = lockOrCreateAccount(tenant.organizationId(), customerId, request.currency());
                    stateMachine.assertValidStatusTransition(account.getStatus(), request.targetStatus());
                    var prev = account.getStatus();
                    account.transitionStatus(request.targetStatus(), now);
                    accountRepository.saveAndFlush(account);

                    auditRecorder.record(new AuditEventCommand(
                            tenant.actorUserId(), tenant.actorRole(), tenant.organizationId(),
                            "CREDIT_ACCOUNT_STATUS_CHANGED", "CREDIT_ACCOUNT", account.getId(),
                            Map.of("from", prev.name(), "to", request.targetStatus().name(),
                                    "reason", request.reason() != null ? request.reason() : ""),
                            clientIp
                    ));
                    return CreditsMapper.toAccountResponse(account);
                }
        ).response();
    }

    @Transactional
    public ReconcileCreditAccountResponse reconcileAccount(String orgHeader, UUID customerId, CurrencyCode currency) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.BILLING_MANAGE);
        CreditAccountEntity account = accountRepository
                .findByOrgAndCustomerAndCurrencyForUpdate(tenant.organizationId(), customerId, currency)
                .orElseThrow(() -> new CreditsException(
                        CreditsErrorCode.CREDIT_ACCOUNT_NOT_FOUND,
                        "Credit account not found for customer and currency " + currency
                ));

        List<CreditLedgerEntryEntity> entries = ledgerRepository
                .findByCreditAccountIdOrderByCreatedAtAscIdAsc(account.getId());
        List<CreditLedgerCalculator.LedgerEntrySpec> specs = entries.stream()
                .map(e -> new CreditLedgerCalculator.LedgerEntrySpec(
                        e.getTransactionType(),
                        Money.of(e.getAmount(), e.getCurrency()),
                        Money.of(e.getSignedWalletDelta(), e.getCurrency()),
                        e.getCurrency()))
                .toList();

        CreditBalanceBreakdown computed = ledgerCalculator.computeFromEntries(account.getCurrency(), specs);
        BigDecimal projected = account.getAvailableBalanceAmount();
        boolean match = projected.compareTo(computed.availableBalance().amount()) == 0;
        if (!match) {
            metrics.recordReconciliationMismatch();
        }
        return new ReconcileCreditAccountResponse(
                account.getId(),
                account.getOrganizationId(),
                account.getCustomerId(),
                account.getCurrency(),
                projected,
                computed.availableBalance().amount(),
                match,
                entries.size(),
                clockProvider.now()
        );
    }

    public CreditAccountEntity lockOrCreateAccount(UUID organizationId, UUID customerId, CurrencyCode currency) {
        boolean existedBefore = accountRepository
                .findByOrganizationIdAndCustomerIdAndCurrency(organizationId, customerId, currency)
                .isPresent();
        if (!existedBefore) {
            lockHelper.ensureCreditAccountExists(organizationId, customerId, currency);
            metrics.recordAccountCreated();
        }
        return accountRepository.findByOrgAndCustomerAndCurrencyForUpdate(organizationId, customerId, currency)
                .orElseThrow(() -> new IllegalStateException("Credit account lock failed after ensure."));
    }

    private String sanitizeKey(String idempotencyKey) {
        return (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey.trim();
    }
}
