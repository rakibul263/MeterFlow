package com.meterflow;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies Spring Modulith module boundaries, acyclic dependencies, and named interface encapsulation.
 */
class ModularityTests {

    @Test
    void verifiesModularStructureAndAllPhase0ModulesExist() {
        ApplicationModules modules = ApplicationModules.of(MeterFlowApplication.class);
        modules.verify();

        Set<String> moduleNames = modules.stream()
                .map(module -> module.getIdentifier().toString())
                .collect(Collectors.toSet());

        assertThat(moduleNames).containsExactlyInAnyOrder(
                "shared",
                "identity",
                "customer",
                "metering",
                "catalogue",
                "subscription",
                "invoicing",
                "credits",
                "livespend",
                "payments",
                "notification",
                "webhook",
                "simulation",
                "reporting"
        );
    }
}
