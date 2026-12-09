package com.meterflow.payments.infrastructure;

import com.meterflow.payments.api.MockPaymentScenarioRuleResponse;
import com.meterflow.payments.api.PaymentProviderOutcome;
import com.meterflow.payments.api.ProviderChargeCommand;
import com.meterflow.payments.application.MeterFlowPaymentProperties;
import com.meterflow.shared.api.UuidV7Generator;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Deterministic in-memory rule store governing local {@link MockPaymentProvider} behavior
 * without randomness, strictly isolated behind platform-admin / configuration controls.
 */
@Component
public class MockPaymentScenarioRegistry {

    private final CopyOnWriteArrayList<ScenarioEntry> rules = new CopyOnWriteArrayList<>();
    private final MeterFlowPaymentProperties properties;

    public MockPaymentScenarioRegistry(MeterFlowPaymentProperties properties) {
        this.properties = properties;
    }

    public MockPaymentScenarioRuleResponse registerRule(
            UUID invoiceId,
            UUID customerId,
            String paymentMethodToken,
            Integer attemptNumber,
            PaymentProviderOutcome outcome,
            String reason
    ) {
        String normalizedToken = (paymentMethodToken == null || paymentMethodToken.isBlank())
                ? null : paymentMethodToken.trim();
        ScenarioEntry entry = new ScenarioEntry(
                UuidV7Generator.next(),
                invoiceId,
                customerId,
                normalizedToken,
                attemptNumber,
                outcome,
                reason
        );
        rules.add(entry);
        return entry.toResponse();
    }

    public boolean deleteRule(UUID ruleId) {
        return rules.removeIf(r -> r.id().equals(ruleId));
    }

    public void clearAll() {
        rules.clear();
    }

    public List<MockPaymentScenarioRuleResponse> listRules() {
        return rules.stream().map(ScenarioEntry::toResponse).toList();
    }

    public ResolvedScenario resolveScenario(ProviderChargeCommand command) {
        Optional<ScenarioEntry> matched = rules.stream()
                .filter(rule -> matches(rule, command))
                .max(Comparator.comparingInt(ScenarioEntry::specificityScore));
        if (matched.isPresent()) {
            ScenarioEntry rule = matched.get();
            return new ResolvedScenario(rule.outcome(), rule.reason());
        }

        PaymentProviderOutcome tokenOutcome = outcomeFromFixtureToken(command.paymentMethodToken());
        if (tokenOutcome != null) {
            return new ResolvedScenario(tokenOutcome, "Fixture payment method token simulation");
        }

        PaymentProviderOutcome defaultOutcome = (properties != null && properties.mock() != null
                && properties.mock().defaultOutcome() != null)
                ? properties.mock().defaultOutcome()
                : PaymentProviderOutcome.SUCCEEDED;
        return new ResolvedScenario(defaultOutcome, "Configured default mock provider outcome");
    }

    private boolean matches(ScenarioEntry rule, ProviderChargeCommand command) {
        if (rule.invoiceId() != null && !rule.invoiceId().equals(command.invoiceId())) {
            return false;
        }
        if (rule.customerId() != null && !rule.customerId().equals(command.customerId())) {
            return false;
        }
        if (rule.paymentMethodToken() != null && !rule.paymentMethodToken().equals(command.paymentMethodToken())) {
            return false;
        }
        if (rule.attemptNumber() != null && !rule.attemptNumber().equals(command.attemptNumber())) {
            return false;
        }
        return true;
    }

    private static PaymentProviderOutcome outcomeFromFixtureToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return null;
        }
        return switch (rawToken.trim().toLowerCase()) {
            case "tok_declined", "pm_declined" -> PaymentProviderOutcome.DECLINED;
            case "tok_insufficient_funds", "pm_insufficient_funds" -> PaymentProviderOutcome.INSUFFICIENT_FUNDS;
            case "tok_temp_error", "pm_temp_error" -> PaymentProviderOutcome.TEMPORARY_ERROR;
            case "tok_timeout", "pm_timeout" -> PaymentProviderOutcome.TIMEOUT;
            default -> null;
        };
    }

    public record ResolvedScenario(PaymentProviderOutcome outcome, String reason) {
    }

    private record ScenarioEntry(
            UUID id,
            UUID invoiceId,
            UUID customerId,
            String paymentMethodToken,
            Integer attemptNumber,
            PaymentProviderOutcome outcome,
            String reason
    ) {
        int specificityScore() {
            int score = 0;
            if (invoiceId != null) {
                score += 8;
            }
            if (customerId != null) {
                score += 4;
            }
            if (paymentMethodToken != null) {
                score += 2;
            }
            if (attemptNumber != null) {
                score += 1;
            }
            return score;
        }

        MockPaymentScenarioRuleResponse toResponse() {
            return new MockPaymentScenarioRuleResponse(
                    id, invoiceId, customerId, paymentMethodToken, attemptNumber, outcome, reason);
        }
    }
}
