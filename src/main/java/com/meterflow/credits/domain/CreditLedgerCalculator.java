package com.meterflow.credits.domain;

import com.meterflow.credits.api.CreditAdjustmentDirection;
import com.meterflow.credits.api.CreditLedgerTransactionType;
import com.meterflow.credits.api.CreditNoteSettlementType;
import com.meterflow.credits.api.CreditReversalTargetType;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Pure append-only ledger sign convention calculator and full balance reconciliation engine.
 */
@Component
public class CreditLedgerCalculator {

    public Money requireStrictlyPositiveAmount(BigDecimal rawAmount, CurrencyCode currency) {
        if (rawAmount == null || currency == null) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_CREDIT_AMOUNT,
                    "Credit amount and currency are required."
            );
        }
        Money money = Money.of(rawAmount, currency);
        if (money.isNegative() || money.isZero()) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_CREDIT_AMOUNT,
                    "Credit movement amount must be strictly greater than zero (was " + money + ")."
            );
        }
        return money;
    }

    public Money walletDeltaForGrant(Money amount) {
        requireStrictlyPositiveAmount(amount.amount(), amount.currency());
        return amount;
    }

    public Money walletDeltaForPurchase(Money amount) {
        requireStrictlyPositiveAmount(amount.amount(), amount.currency());
        return amount;
    }

    public Money walletDeltaForApplication(Money amount) {
        requireStrictlyPositiveAmount(amount.amount(), amount.currency());
        return Money.of(amount.amount().negate(), amount.currency());
    }

    public Money walletDeltaForExpiration(Money amount) {
        requireStrictlyPositiveAmount(amount.amount(), amount.currency());
        return Money.of(amount.amount().negate(), amount.currency());
    }

    public Money walletDeltaForAdjustment(Money amount, CreditAdjustmentDirection direction) {
        Objects.requireNonNull(direction, "direction is required");
        requireStrictlyPositiveAmount(amount.amount(), amount.currency());
        return direction == CreditAdjustmentDirection.INCREASE
                ? amount
                : Money.of(amount.amount().negate(), amount.currency());
    }

    public Money walletDeltaForReversal(Money amount, CreditReversalTargetType targetType, CreditNoteSettlementType cnSettlementType) {
        Objects.requireNonNull(targetType, "targetType is required");
        requireStrictlyPositiveAmount(amount.amount(), amount.currency());
        return switch (targetType) {
            case CREDIT_APPLICATION -> amount; // restoring previously debited wallet balance
            case CREDIT_GRANT -> Money.of(amount.amount().negate(), amount.currency());
            case CREDIT_NOTE -> cnSettlementType == CreditNoteSettlementType.GRANT_TO_CREDIT_ACCOUNT
                    ? Money.of(amount.amount().negate(), amount.currency())
                    : Money.zero(amount.currency());
        };
    }

    public CreditBalanceBreakdown computeFromEntries(CurrencyCode currency, List<LedgerEntrySpec> entries) {
        Money granted = Money.zero(currency);
        Money purchased = Money.zero(currency);
        Money applied = Money.zero(currency);
        Money reversedNet = Money.zero(currency);
        Money expired = Money.zero(currency);
        Money adjustedNet = Money.zero(currency);
        Money running = Money.zero(currency);

        for (LedgerEntrySpec e : entries) {
            if (e.currency() != currency) {
                throw new CreditsException(
                        CreditsErrorCode.LEDGER_INVARIANT_VIOLATION,
                        "Ledger entry currency " + e.currency() + " mismatches account currency " + currency
                );
            }
            e.amount().validateCurrencyCompatibility(currency);
            e.walletDelta().validateCurrencyCompatibility(currency);
            if (e.amount().isZero() || e.amount().isNegative()) {
                throw new CreditsException(
                        CreditsErrorCode.LEDGER_INVARIANT_VIOLATION,
                        "Ledger entry magnitude must stay strictly positive."
                );
            }

            running = running.add(e.walletDelta());
            if (running.isNegative()) {
                throw new CreditsException(
                        CreditsErrorCode.LEDGER_INVARIANT_VIOLATION,
                        "Running ledger balance became negative (" + running + ") at transaction " + e.transactionType()
                );
            }

            switch (e.transactionType()) {
                case CREDIT_GRANTED -> granted = granted.add(e.walletDelta());
                case CREDIT_PURCHASED -> purchased = purchased.add(e.walletDelta());
                case CREDIT_APPLIED -> applied = applied.add(e.amount());
                case CREDIT_EXPIRED -> expired = expired.add(e.amount());
                case CREDIT_REVERSED -> reversedNet = reversedNet.add(e.walletDelta());
                case CREDIT_ADJUSTED -> adjustedNet = adjustedNet.add(e.walletDelta());
                case CREDIT_NOTE_ISSUED -> {
                    if (!e.walletDelta().isZero()) {
                        granted = granted.add(e.walletDelta());
                    }
                }
                case CREDIT_NOTE_APPLIED, CREDIT_REFUNDED -> {
                    if (!e.walletDelta().isZero()) {
                        reversedNet = reversedNet.add(e.walletDelta());
                    }
                }
            }
        }

        return new CreditBalanceBreakdown(
                currency, granted, purchased, applied, reversedNet, expired, adjustedNet, running);
    }

    public record LedgerEntrySpec(
            CreditLedgerTransactionType transactionType,
            Money amount,
            Money walletDelta,
            CurrencyCode currency
    ) {
    }
}
