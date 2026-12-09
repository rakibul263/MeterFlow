package com.meterflow.payments.application;

import com.meterflow.payments.api.ConfigureMockScenarioRequest;
import com.meterflow.payments.api.MockPaymentScenarioRuleResponse;
import com.meterflow.payments.domain.PaymentErrorCode;
import com.meterflow.payments.domain.PaymentException;
import com.meterflow.payments.infrastructure.MockPaymentProvider;
import com.meterflow.payments.infrastructure.MockPaymentScenarioRegistry;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.PlatformRole;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Controlled platform-admin-only application service managing deterministic mock payment provider scenarios
 * for local verification and automated testing. Ordinary tenant users have zero access.
 */
@Service
public class MockPaymentSimulationService {

    private final PaymentOrganizationContextResolver contextResolver;
    private final MockPaymentScenarioRegistry scenarioRegistry;
    private final MockPaymentProvider mockPaymentProvider;
    private final AuditRecorder auditRecorder;

    public MockPaymentSimulationService(
            PaymentOrganizationContextResolver contextResolver,
            MockPaymentScenarioRegistry scenarioRegistry,
            MockPaymentProvider mockPaymentProvider,
            AuditRecorder auditRecorder
    ) {
        this.contextResolver = contextResolver;
        this.scenarioRegistry = scenarioRegistry;
        this.mockPaymentProvider = mockPaymentProvider;
        this.auditRecorder = auditRecorder;
    }

    public MockPaymentScenarioRuleResponse registerRule(ConfigureMockScenarioRequest request, String clientIp) {
        var actor = contextResolver.requirePlatformAdmin();
        MockPaymentScenarioRuleResponse created = scenarioRegistry.registerRule(
                request.invoiceId(),
                request.customerId(),
                request.paymentMethodToken(),
                request.attemptNumber(),
                request.outcome(),
                request.reason()
        );
        auditRecorder.record(new AuditEventCommand(
                actor.userId(), PlatformRole.PLATFORM_ADMIN.name(), null,
                "MOCK_PAYMENT_SCENARIO_CREATED", "MOCK_PAYMENT_SCENARIO", created.id(),
                Map.of("outcome", created.outcome().name()), clientIp
        ));
        return created;
    }

    public List<MockPaymentScenarioRuleResponse> listRules() {
        contextResolver.requirePlatformAdmin();
        return scenarioRegistry.listRules();
    }

    public void deleteRule(UUID ruleId) {
        contextResolver.requirePlatformAdmin();
        if (!scenarioRegistry.deleteRule(ruleId)) {
            throw new PaymentException(
                    PaymentErrorCode.PAYMENT_NOT_FOUND,
                    "Mock payment scenario rule " + ruleId + " was not found."
            );
        }
    }

    public void clearAll() {
        contextResolver.requirePlatformAdmin();
        scenarioRegistry.clearAll();
        mockPaymentProvider.clearIdempotencyCache();
    }
}
