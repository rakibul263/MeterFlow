package com.meterflow.payments.infrastructure;

import com.meterflow.payments.api.PaymentProvider;
import com.meterflow.payments.api.PaymentProviderOutcome;
import com.meterflow.payments.api.ProviderChargeCommand;
import com.meterflow.payments.api.ProviderChargeResult;
import com.meterflow.payments.domain.TokenSanitizer;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Deterministic local {@link PaymentProvider} implementation simulating realistic gateway
 * approvals, declines, insufficient funds, temporary errors, timeouts, and idempotent replays
 * without any external HTTP or paid gateway dependencies.
 */
@Component
public class MockPaymentProvider implements PaymentProvider {

    public static final String PROVIDER_NAME = "MOCK_PROVIDER";

    private final MockPaymentScenarioRegistry scenarioRegistry;
    private final ConcurrentHashMap<String, ProviderChargeResult> idempotencyStore = new ConcurrentHashMap<>();

    public MockPaymentProvider(MockPaymentScenarioRegistry scenarioRegistry) {
        this.scenarioRegistry = scenarioRegistry;
    }

    @Override
    public String providerName() {
        return PROVIDER_NAME;
    }

    @Override
    public ProviderChargeResult charge(ProviderChargeCommand command) {
        Objects.requireNonNull(command, "ProviderChargeCommand must not be null");
        String idemKey = (command.idempotencyKey() != null && !command.idempotencyKey().isBlank())
                ? command.idempotencyKey()
                : command.attemptId().toString();

        return idempotencyStore.computeIfAbsent(idemKey, key -> executeDeterministicCharge(command, key));
    }

    public void clearIdempotencyCache() {
        idempotencyStore.clear();
    }

    private ProviderChargeResult executeDeterministicCharge(
            ProviderChargeCommand command,
            String providerIdempotencyKey
    ) {
        MockPaymentScenarioRegistry.ResolvedScenario scenario = scenarioRegistry.resolveScenario(command);
        PaymentProviderOutcome outcome = scenario.outcome();

        String deterministicRef = "mock_tx_" + UUID.nameUUIDFromBytes(
                providerIdempotencyKey.getBytes(StandardCharsets.UTF_8))
                .toString()
                .replace("-", "")
                .substring(0, 18);

        String responseCode = switch (outcome) {
            case SUCCEEDED -> "APPROVED";
            case DECLINED -> "CARD_DECLINED";
            case INSUFFICIENT_FUNDS -> "INSUFFICIENT_FUNDS";
            case TEMPORARY_ERROR -> "PROVIDER_TEMPORARY_UNAVAILABLE";
            case TIMEOUT -> "GATEWAY_TIMEOUT";
        };

        String message = (scenario.reason() != null && !scenario.reason().isBlank())
                ? scenario.reason()
                : switch (outcome) {
            case SUCCEEDED -> "Mock charge approved cleanly.";
            case DECLINED -> "Mock card charge declined by simulated issuer.";
            case INSUFFICIENT_FUNDS -> "Simulated customer funding source has insufficient funds.";
            case TEMPORARY_ERROR -> "Simulated transient payment provider upstream error.";
            case TIMEOUT -> "Simulated payment provider timeout; outcome requires verification.";
        };

        Map<String, Object> rawMetadata = new LinkedHashMap<>();
        rawMetadata.put("provider", PROVIDER_NAME);
        rawMetadata.put("deterministicReference", deterministicRef);
        rawMetadata.put("attemptNumber", command.attemptNumber());
        rawMetadata.put("currency", command.amount().currency().name());
        rawMetadata.put("amount", command.amount().amount().toPlainString());
        if (command.retryDayOffset() != null) {
            rawMetadata.put("retryDayOffset", command.retryDayOffset());
        }
        String maskedToken = TokenSanitizer.maskToken(command.paymentMethodToken());
        if (maskedToken != null) {
            rawMetadata.put("maskedMethod", maskedToken);
        }

        return new ProviderChargeResult(
                outcome,
                deterministicRef,
                responseCode,
                message,
                TokenSanitizer.sanitizeMetadata(rawMetadata),
                outcome == PaymentProviderOutcome.TIMEOUT ? 5000L : 12L
        );
    }
}
