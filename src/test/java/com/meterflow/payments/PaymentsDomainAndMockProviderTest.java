package com.meterflow.payments;

import com.meterflow.payments.api.ConfigureMockScenarioRequest;
import com.meterflow.payments.api.CustomerPaymentAccountStatus;
import com.meterflow.payments.api.DunningState;
import com.meterflow.payments.api.InvoicePaymentStatus;
import com.meterflow.payments.api.PaymentAttemptTriggerSource;
import com.meterflow.payments.api.PaymentProviderOutcome;
import com.meterflow.payments.api.PaymentStatus;
import com.meterflow.payments.api.ProviderChargeCommand;
import com.meterflow.payments.api.ProviderChargeResult;
import com.meterflow.payments.application.MeterFlowPaymentProperties;
import com.meterflow.payments.domain.AccountStandingEvaluator;
import com.meterflow.payments.domain.DunningSchedulePolicy;
import com.meterflow.payments.domain.DunningStateMachine;
import com.meterflow.payments.domain.InvoicePayableCalculator;
import com.meterflow.payments.domain.PaymentErrorCode;
import com.meterflow.payments.domain.PaymentException;
import com.meterflow.payments.domain.PaymentStateMachine;
import com.meterflow.payments.domain.TokenSanitizer;
import com.meterflow.payments.infrastructure.MockPaymentProvider;
import com.meterflow.payments.infrastructure.MockPaymentScenarioRegistry;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import com.meterflow.subscription.api.SubscriptionOperation;
import com.meterflow.subscription.api.SubscriptionStatus;
import com.meterflow.subscription.domain.SubscriptionException;
import com.meterflow.subscription.domain.SubscriptionStateMachine;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentsDomainAndMockProviderTest {

    private final PaymentStateMachine paymentStateMachine = new PaymentStateMachine();
    private final DunningStateMachine dunningStateMachine = new DunningStateMachine();
    private final DunningSchedulePolicy schedulePolicy = new DunningSchedulePolicy();
    private final InvoicePayableCalculator payableCalculator = new InvoicePayableCalculator();
    private final AccountStandingEvaluator standingEvaluator = new AccountStandingEvaluator();
    private final SubscriptionStateMachine subscriptionStateMachine = new SubscriptionStateMachine();

    @Test
    void enforcesPaymentAndDunningAndSubscriptionDunningStateMachines() {
        paymentStateMachine.assertTransitionAllowed(PaymentStatus.PENDING, PaymentStatus.PROCESSING);
        paymentStateMachine.assertTransitionAllowed(PaymentStatus.PROCESSING, PaymentStatus.REQUIRES_REVIEW);
        paymentStateMachine.assertTransitionAllowed(PaymentStatus.REQUIRES_REVIEW, PaymentStatus.SUCCEEDED);
        paymentStateMachine.assertTransitionAllowed(PaymentStatus.FAILED, PaymentStatus.PROCESSING);

        assertThatThrownBy(() -> paymentStateMachine.assertTransitionAllowed(PaymentStatus.SUCCEEDED, PaymentStatus.FAILED))
                .isInstanceOf(PaymentException.class)
                .extracting(ex -> ((PaymentException) ex).getErrorCode())
                .isEqualTo(PaymentErrorCode.INVALID_STATE_TRANSITION);

        dunningStateMachine.assertTransitionAllowed(DunningState.PAST_DUE, DunningState.RETRYING);
        dunningStateMachine.assertTransitionAllowed(DunningState.RETRYING, DunningState.SUSPENDED);
        dunningStateMachine.assertTransitionAllowed(DunningState.SUSPENDED, DunningState.RECOVERED);

        assertThatThrownBy(() -> dunningStateMachine.assertTransitionAllowed(DunningState.RECOVERED, DunningState.PAST_DUE))
                .isInstanceOf(PaymentException.class)
                .extracting(ex -> ((PaymentException) ex).getErrorCode())
                .isEqualTo(PaymentErrorCode.INVALID_STATE_TRANSITION);

        assertThat(subscriptionStateMachine.validateTransition(
                SubscriptionStatus.ACTIVE, SubscriptionOperation.MARK_PAST_DUE))
                .isEqualTo(SubscriptionStatus.PAST_DUE);
        assertThat(subscriptionStateMachine.validateTransition(
                SubscriptionStatus.PAST_DUE, SubscriptionOperation.SUSPEND_FOR_NON_PAYMENT))
                .isEqualTo(SubscriptionStatus.SUSPENDED);
        assertThat(subscriptionStateMachine.validateTransition(
                SubscriptionStatus.SUSPENDED, SubscriptionOperation.REACTIVATE_FROM_DUNNING))
                .isEqualTo(SubscriptionStatus.ACTIVE);
        assertThatThrownBy(() -> subscriptionStateMachine.validateTransition(
                SubscriptionStatus.PAUSED, SubscriptionOperation.MARK_PAST_DUE))
                .isInstanceOf(SubscriptionException.class);
        assertThatThrownBy(() -> subscriptionStateMachine.validateTransition(
                SubscriptionStatus.CANCELLED, SubscriptionOperation.REACTIVATE_FROM_DUNNING))
                .isInstanceOf(SubscriptionException.class);
    }

    @Test
    void computesDay1Day3Day7DunningScheduleAndTriggerMappingDeterministically() {
        Instant failedAt = Instant.parse("2026-06-15T10:30:00Z");
        List<DunningSchedulePolicy.ScheduledRetrySpec> specs = schedulePolicy.buildSchedule(failedAt, null);

        assertThat(specs).extracting(DunningSchedulePolicy.ScheduledRetrySpec::retryDayOffset)
                .containsExactly(1, 3, 7);
        assertThat(specs).extracting(DunningSchedulePolicy.ScheduledRetrySpec::scheduledAt)
                .containsExactly(
                        Instant.parse("2026-06-16T10:30:00Z"),
                        Instant.parse("2026-06-18T10:30:00Z"),
                        Instant.parse("2026-06-22T10:30:00Z")
                );
        assertThat(PaymentAttemptTriggerSource.forRetryDayOffset(1)).isEqualTo(PaymentAttemptTriggerSource.DUNNING_DAY_1);
        assertThat(PaymentAttemptTriggerSource.forRetryDayOffset(3)).isEqualTo(PaymentAttemptTriggerSource.DUNNING_DAY_3);
        assertThat(PaymentAttemptTriggerSource.forRetryDayOffset(7)).isEqualTo(PaymentAttemptTriggerSource.DUNNING_DAY_7);

        assertThatThrownBy(() -> schedulePolicy.buildSchedule(failedAt, List.of(0, 3)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void computesPayableAfterCreditsAndRejectsOverpaymentOrCurrencyMismatch() {
        var partialSnapshot = payableCalculator.computePayable(
                new BigDecimal("1000.00"),
                new BigDecimal("700.00"),
                new BigDecimal("250.00"),
                CurrencyCode.BDT,
                null
        );
        assertThat(partialSnapshot.outstanding().amount()).isEqualByComparingTo("450.00");
        assertThat(partialSnapshot.paymentStatus()).isEqualTo(InvoicePaymentStatus.PARTIALLY_PAID);

        var fullPaid = payableCalculator.computePayable(
                new BigDecimal("1000.00"),
                new BigDecimal("700.00"),
                new BigDecimal("700.00"),
                CurrencyCode.BDT,
                DunningState.PAST_DUE
        );
        assertThat(fullPaid.outstanding().isZero()).isTrue();
        assertThat(fullPaid.paymentStatus()).isEqualTo(InvoicePaymentStatus.PAID);

        Money partialCharge = payableCalculator.resolveRequestedChargeAmount(
                new BigDecimal("150.00"), CurrencyCode.BDT, partialSnapshot.outstanding(), true);
        assertThat(partialCharge.amount()).isEqualByComparingTo("150.00");

        assertThatThrownBy(() -> payableCalculator.resolveRequestedChargeAmount(
                new BigDecimal("450.01"), CurrencyCode.BDT, partialSnapshot.outstanding(), true))
                .isInstanceOf(PaymentException.class)
                .extracting(ex -> ((PaymentException) ex).getErrorCode())
                .isEqualTo(PaymentErrorCode.PAYMENT_EXCEEDS_OUTSTANDING_BALANCE);

        assertThatThrownBy(() -> payableCalculator.resolveRequestedChargeAmount(
                new BigDecimal("100.00"), CurrencyCode.USD, partialSnapshot.outstanding(), true))
                .isInstanceOf(PaymentException.class)
                .extracting(ex -> ((PaymentException) ex).getErrorCode())
                .isEqualTo(PaymentErrorCode.CURRENCY_MISMATCH);

        assertThatThrownBy(() -> payableCalculator.resolveRequestedChargeAmount(
                new BigDecimal("100.00"), CurrencyCode.BDT, partialSnapshot.outstanding(), false))
                .isInstanceOf(PaymentException.class)
                .extracting(ex -> ((PaymentException) ex).getErrorCode())
                .isEqualTo(PaymentErrorCode.PARTIAL_PAYMENTS_DISABLED);
    }

    @Test
    void enforcesConservativeReactivationAndMetadataTokenSanitization() {
        assertThat(standingEvaluator.evaluateTargetStatus(true, List.of()))
                .isEqualTo(CustomerPaymentAccountStatus.SUSPENDED);
        assertThat(standingEvaluator.evaluateTargetStatus(false, List.of(DunningState.SUSPENDED, DunningState.PAST_DUE)))
                .isEqualTo(CustomerPaymentAccountStatus.SUSPENDED);
        assertThat(standingEvaluator.evaluateTargetStatus(false, List.of(DunningState.PAST_DUE)))
                .isEqualTo(CustomerPaymentAccountStatus.PAST_DUE);
        assertThat(standingEvaluator.isEligibleForFullReactivation(false, List.of(DunningState.PAST_DUE)))
                .isFalse();
        assertThat(standingEvaluator.isEligibleForFullReactivation(false, List.of()))
                .isTrue();

        assertThat(TokenSanitizer.maskToken("tok_visa_12345678")).isEqualTo("tok_****5678");
        Map<String, Object> clean = TokenSanitizer.sanitizeMetadata(Map.of(
                "provider", "MOCK_PROVIDER",
                "cardNumber", "4111111111111111",
                "api_secret", "top-secret",
                "cvv", "999"
        ));
        assertThat(clean.get("provider")).isEqualTo("MOCK_PROVIDER");
        assertThat(clean.get("cardNumber")).isEqualTo("[REDACTED]");
        assertThat(clean.get("api_secret")).isEqualTo("[REDACTED]");
        assertThat(clean.get("cvv")).isEqualTo("[REDACTED]");
    }

    @Test
    void mockPaymentProviderExecutesDeterministicallyWithScenarioPrecedenceAndIdempotency() {
        var props = new MeterFlowPaymentProperties(
                true, true, "MOCK_PROVIDER", Duration.ofDays(30),
                new MeterFlowPaymentProperties.DunningConfig(List.of(1, 3, 7), false, 5000L, 50),
                new MeterFlowPaymentProperties.MockConfig(PaymentProviderOutcome.SUCCEEDED, false)
        );
        var registry = new MockPaymentScenarioRegistry(props);
        var provider = new MockPaymentProvider(registry);

        UUID orgId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();

        registry.registerRule(invId, null, null, 2, PaymentProviderOutcome.INSUFFICIENT_FUNDS, "Attempt 2 broke");
        registry.registerRule(null, custId, null, null, PaymentProviderOutcome.DECLINED, "Customer default decline");

        ProviderChargeCommand cmdAttempt1 = new ProviderChargeCommand(
                UUID.randomUUID(), UUID.randomUUID(), orgId, custId, invId,
                Money.of("99.00", CurrencyCode.USD), null, "k-1", 1, null, Instant.now());
        ProviderChargeResult res1 = provider.charge(cmdAttempt1);
        assertThat(res1.outcome()).isEqualTo(PaymentProviderOutcome.DECLINED);
        assertThat(res1.responseCode()).isEqualTo("CARD_DECLINED");

        // Idempotent replay with same key returns identical result even after clearing registry
        registry.clearAll();
        ProviderChargeResult res1Replay = provider.charge(cmdAttempt1);
        assertThat(res1Replay).isEqualTo(res1);

        // Fixture token failure scenarios
        assertThat(provider.charge(new ProviderChargeCommand(
                UUID.randomUUID(), UUID.randomUUID(), orgId, custId, invId,
                Money.of("50.00", CurrencyCode.USD), "tok_timeout", "k-to", 1, null, Instant.now()))
                .outcome()).isEqualTo(PaymentProviderOutcome.TIMEOUT);
        assertThat(provider.charge(new ProviderChargeCommand(
                UUID.randomUUID(), UUID.randomUUID(), orgId, custId, invId,
                Money.of("50.00", CurrencyCode.USD), "tok_insufficient_funds", "k-ins", 1, null, Instant.now()))
                .outcome()).isEqualTo(PaymentProviderOutcome.INSUFFICIENT_FUNDS);
        assertThat(provider.charge(new ProviderChargeCommand(
                UUID.randomUUID(), UUID.randomUUID(), orgId, custId, invId,
                Money.of("50.00", CurrencyCode.USD), "tok_temp_error", "k-tmp", 1, null, Instant.now()))
                .outcome()).isEqualTo(PaymentProviderOutcome.TEMPORARY_ERROR);
    }
}

