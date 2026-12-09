package com.meterflow.credits.application;

import com.meterflow.credits.api.CreditExpiredEvent;
import com.meterflow.credits.api.CreditGrantStatus;
import com.meterflow.credits.api.CreditLedgerTransactionType;
import com.meterflow.credits.domain.CreditLedgerCalculator;
import com.meterflow.credits.infrastructure.persistence.CreditAccountEntity;
import com.meterflow.credits.infrastructure.persistence.CreditAccountJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditExpirationEntity;
import com.meterflow.credits.infrastructure.persistence.CreditExpirationJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditGrantEntity;
import com.meterflow.credits.infrastructure.persistence.CreditGrantJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditLedgerEntryEntity;
import com.meterflow.credits.infrastructure.persistence.CreditLedgerEntryJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.OutboxCommand;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.domain.Money;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Isolated {@code REQUIRES_NEW} executor expiring one credit grant safely under strict lock order
 * ({@code CreditAccount -> CreditGrant}) to guarantee deadlock-free concurrency with invoice credit applications.
 */
@Service
public class SingleGrantExpirationExecutor {

    public static final String EXPIRATION_POLICY = "FEFO_EXPIRES_AT_UTC";

    private final CreditGrantJpaRepository grantRepository;
    private final CreditAccountJpaRepository accountRepository;
    private final CreditLedgerEntryJpaRepository ledgerRepository;
    private final CreditExpirationJpaRepository expirationRepository;
    private final CreditLedgerCalculator ledgerCalculator;
    private final ApplicationEventPublisher eventPublisher;
    private final OutboxWriter outboxWriter;
    private final ClockProvider clockProvider;
    private final CreditMetrics metrics;

    public SingleGrantExpirationExecutor(
            CreditGrantJpaRepository grantRepository,
            CreditAccountJpaRepository accountRepository,
            CreditLedgerEntryJpaRepository ledgerRepository,
            CreditExpirationJpaRepository expirationRepository,
            CreditLedgerCalculator ledgerCalculator,
            ApplicationEventPublisher eventPublisher,
            OutboxWriter outboxWriter,
            ClockProvider clockProvider,
            CreditMetrics metrics
    ) {
        this.grantRepository = grantRepository;
        this.accountRepository = accountRepository;
        this.ledgerRepository = ledgerRepository;
        this.expirationRepository = expirationRepository;
        this.ledgerCalculator = ledgerCalculator;
        this.eventPublisher = eventPublisher;
        this.outboxWriter = outboxWriter;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean expireSingleGrantRequiresNew(UUID grantId) {
        CreditGrantEntity initial = grantRepository.findById(grantId).orElse(null);
        if (initial == null) {
            return false;
        }
        // Strict lock hierarchy matching CreditApplicationService: lock CreditAccount BEFORE CreditGrant
        CreditAccountEntity lockedAccount = accountRepository
                .findByIdAndOrganizationIdForUpdate(initial.getCreditAccountId(), initial.getOrganizationId())
                .orElse(null);
        if (lockedAccount == null) {
            return false;
        }
        CreditGrantEntity lockedGrant = grantRepository
                .findByIdAndOrganizationIdForUpdate(grantId, initial.getOrganizationId())
                .orElse(null);
        if (lockedGrant == null) {
            return false;
        }

        Instant now = clockProvider.now();
        return expireAlreadyLockedGrant(lockedAccount, lockedGrant, now);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean expireAlreadyLockedGrant(
            CreditAccountEntity lockedAccount,
            CreditGrantEntity lockedGrant,
            Instant now
    ) {
        if (lockedGrant.getStatus() != CreditGrantStatus.ACTIVE
                || lockedGrant.getExpiresAt() == null
                || lockedGrant.getExpiresAt().isAfter(now)
                || lockedGrant.getRemainingAmount().compareTo(BigDecimal.ZERO) <= 0
                || expirationRepository.existsByCreditGrantId(lockedGrant.getId())) {
            return false;
        }

        Money expiredMoney = ledgerCalculator.requireStrictlyPositiveAmount(
                lockedGrant.getRemainingAmount(), lockedGrant.getCurrency());
        Money walletDelta = ledgerCalculator.walletDeltaForExpiration(expiredMoney);
        Money newBalance = Money.of(lockedAccount.getAvailableBalanceAmount(), lockedAccount.getCurrency())
                .add(walletDelta);

        lockedGrant.expireRemaining(now);
        lockedAccount.applyExpiration(expiredMoney.amount(), now);
        grantRepository.save(lockedGrant);
        accountRepository.save(lockedAccount);

        UUID ledgerId = UuidV7Generator.next();
        ledgerRepository.save(new CreditLedgerEntryEntity(
                ledgerId,
                lockedAccount.getOrganizationId(),
                lockedAccount.getCustomerId(),
                lockedAccount.getId(),
                CreditLedgerTransactionType.CREDIT_EXPIRED,
                expiredMoney.amount(),
                walletDelta.amount(),
                newBalance.amount(),
                lockedAccount.getCurrency(),
                "CREDIT_GRANT",
                lockedGrant.getId(),
                null,
                "EXP:" + lockedGrant.getId(),
                "Automatic expiration of remaining grant balance at " + lockedGrant.getExpiresAt(),
                null,
                "SYSTEM",
                lockedGrant.getExpiresAt(),
                Map.of(
                        "grantId", lockedGrant.getId().toString(),
                        "originalAmount", lockedGrant.getOriginalAmount().toPlainString(),
                        "expiredAmount", expiredMoney.amount().toPlainString(),
                        "policy", EXPIRATION_POLICY
                ),
                now
        ));

        UUID expirationId = UuidV7Generator.next();
        expirationRepository.save(new CreditExpirationEntity(
                expirationId,
                lockedAccount.getOrganizationId(),
                lockedAccount.getId(),
                lockedGrant.getId(),
                expiredMoney.amount(),
                lockedGrant.getCurrency(),
                now,
                EXPIRATION_POLICY,
                ledgerId,
                now
        ));

        eventPublisher.publishEvent(new CreditExpiredEvent(
                expirationId,
                lockedGrant.getId(),
                lockedAccount.getId(),
                lockedAccount.getOrganizationId(),
                lockedAccount.getCustomerId(),
                lockedGrant.getCurrency(),
                expiredMoney.amount(),
                now
        ));
        outboxWriter.enqueue(new OutboxCommand(
                "CREDIT_ACCOUNT",
                lockedAccount.getId(),
                "credit.expired",
                Map.of(
                        "expirationId", expirationId.toString(),
                        "grantId", lockedGrant.getId().toString(),
                        "organizationId", lockedAccount.getOrganizationId().toString(),
                        "customerId", lockedAccount.getCustomerId().toString(),
                        "currency", lockedGrant.getCurrency().name(),
                        "expiredAmount", expiredMoney.amount(),
                        "expiredAt", now.toString()
                )
        ));
        metrics.recordExpired();
        return true;
    }
}
