package com.meterflow;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * Enforces structural architecture invariants across the MeterFlow codebase.
 */
class ArchitectureRulesTest {

    private final JavaClasses importedClasses = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.meterflow");

    @Test
    void modulePackagesHaveNoCircularDependencies() {
        slices().matching("com.meterflow.(*)..")
                .should().beFreeOfCycles()
                .check(importedClasses);
    }

    @Test
    void sharedModuleDoesNotDependOnBusinessModules() {
        noClasses()
                .that().resideInAPackage("com.meterflow.shared..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.meterflow.identity..",
                        "com.meterflow.customer..",
                        "com.meterflow.metering..",
                        "com.meterflow.catalogue..",
                        "com.meterflow.subscription..",
                        "com.meterflow.invoicing..",
                        "com.meterflow.credits..",
                        "com.meterflow.livespend..",
                        "com.meterflow.payments..",
                        "com.meterflow.notification..",
                        "com.meterflow.webhook..",
                        "com.meterflow.simulation..",
                        "com.meterflow.reporting.."
                )
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void noFieldInjectionAllowed() {
        fields()
                .should().notBeAnnotatedWith(Autowired.class)
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void noFloatingPointPrimitivesInBusinessPackages() {
        fields()
                .that().areDeclaredInClassesThat().resideOutsideOfPackage("com.meterflow.shared..")
                .should().notHaveRawType(double.class)
                .andShould().notHaveRawType(Double.class)
                .andShould().notHaveRawType(float.class)
                .andShould().notHaveRawType(Float.class)
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void identityAndCustomerDoNotAccessEachOthersInternalPackages() {
        noClasses()
                .that().resideInAPackage("com.meterflow.customer..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.meterflow.identity.domain..",
                        "com.meterflow.identity.application..",
                        "com.meterflow.identity.infrastructure.."
                )
                .check(importedClasses);

        noClasses()
                .that().resideInAPackage("com.meterflow.identity..")
                .should().dependOnClassesThat().resideInAnyPackage("com.meterflow.customer..")
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void meteringDoesNotDependOnCatalogueSubscriptionsInvoicesOrPayments() {
        noClasses()
                .that().resideInAPackage("com.meterflow.metering..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.meterflow.catalogue..",
                        "com.meterflow.subscription..",
                        "com.meterflow.invoicing..",
                        "com.meterflow.credits..",
                        "com.meterflow.livespend..",
                        "com.meterflow.payments..",
                        "com.meterflow.identity..",
                        "com.meterflow.notification..",
                        "com.meterflow.webhook..",
                        "com.meterflow.simulation..",
                        "com.meterflow.reporting.."
                )
                .check(importedClasses);
    }

    @Test
    void catalogueDomainDoesNotDependOnWebPersistenceOrInfrastructure() {
        noClasses()
                .that().resideInAPackage("com.meterflow.catalogue.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework.web..",
                        "jakarta.servlet..",
                        "jakarta.persistence..",
                        "org.springframework.data..",
                        "com.meterflow.catalogue.infrastructure..",
                        "com.meterflow.catalogue.application.."
                )
                .check(importedClasses);
    }

    @Test
    void catalogueDoesNotDependOnDownstreamBillingModules() {
        noClasses()
                .that().resideInAPackage("com.meterflow.catalogue..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.meterflow.subscription..",
                        "com.meterflow.invoicing..",
                        "com.meterflow.credits..",
                        "com.meterflow.livespend..",
                        "com.meterflow.payments..",
                        "com.meterflow.identity..",
                        "com.meterflow.notification..",
                        "com.meterflow.webhook..",
                        "com.meterflow.simulation..",
                        "com.meterflow.reporting.."
                )
                .check(importedClasses);
    }

    @Test
    void subscriptionDomainDoesNotDependOnWebPersistenceOrInfrastructure() {
        noClasses()
                .that().resideInAPackage("com.meterflow.subscription.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework.web..",
                        "jakarta.servlet..",
                        "jakarta.persistence..",
                        "org.springframework.data..",
                        "com.meterflow.subscription.infrastructure..",
                        "com.meterflow.subscription.application.."
                )
                .check(importedClasses);
    }

    @Test
    void subscriptionDoesNotAccessPricingInternalsOrDownstreamBillingModules() {
        noClasses()
                .that().resideInAPackage("com.meterflow.subscription..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.meterflow.catalogue.domain..",
                        "com.meterflow.catalogue.infrastructure..",
                        "com.meterflow.catalogue.application..",
                        "com.meterflow.metering.domain..",
                        "com.meterflow.metering.infrastructure..",
                        "com.meterflow.metering.application..",
                        "com.meterflow.invoicing..",
                        "com.meterflow.credits..",
                        "com.meterflow.payments..",
                        "com.meterflow.notification..",
                        "com.meterflow.webhook..",
                        "com.meterflow.simulation..",
                        "com.meterflow.reporting.."
                )
                .check(importedClasses);
    }

    @Test
    void invoicingDomainDoesNotDependOnWebPersistenceBatchOrInfrastructure() {
        noClasses()
                .that().resideInAPackage("com.meterflow.invoicing.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework.web..",
                        "jakarta.servlet..",
                        "jakarta.persistence..",
                        "org.springframework.data..",
                        "org.springframework.batch..",
                        "com.meterflow.invoicing.infrastructure..",
                        "com.meterflow.invoicing.application.."
                )
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void invoicingDoesNotAccessUpstreamInternalsOrDownstreamModules() {
        noClasses()
                .that().resideInAPackage("com.meterflow.invoicing..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.meterflow.catalogue.domain..",
                        "com.meterflow.catalogue.infrastructure..",
                        "com.meterflow.catalogue.application..",
                        "com.meterflow.metering.domain..",
                        "com.meterflow.metering.infrastructure..",
                        "com.meterflow.metering.application..",
                        "com.meterflow.subscription.domain..",
                        "com.meterflow.subscription.infrastructure..",
                        "com.meterflow.subscription.application..",
                        "com.meterflow.customer.domain..",
                        "com.meterflow.customer.infrastructure..",
                        "com.meterflow.customer.application..",
                        "com.meterflow.payments..",
                        "com.meterflow.credits..",
                        "com.meterflow.identity..",
                        "com.meterflow.notification..",
                        "com.meterflow.webhook..",
                        "com.meterflow.simulation..",
                        "com.meterflow.reporting.."
                )
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void creditsDomainDoesNotDependOnWebPersistenceOrInfrastructure() {
        noClasses()
                .that().resideInAPackage("com.meterflow.credits.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework.web..",
                        "jakarta.servlet..",
                        "jakarta.persistence..",
                        "org.springframework.data..",
                        "org.springframework.batch..",
                        "com.meterflow.credits.infrastructure..",
                        "com.meterflow.credits.application.."
                )
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void creditsDoesNotAccessUpstreamInternalsOrDownstreamModules() {
        noClasses()
                .that().resideInAPackage("com.meterflow.credits..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.meterflow.catalogue.domain..",
                        "com.meterflow.catalogue.infrastructure..",
                        "com.meterflow.catalogue.application..",
                        "com.meterflow.metering.domain..",
                        "com.meterflow.metering.infrastructure..",
                        "com.meterflow.metering.application..",
                        "com.meterflow.subscription.domain..",
                        "com.meterflow.subscription.infrastructure..",
                        "com.meterflow.subscription.application..",
                        "com.meterflow.customer.domain..",
                        "com.meterflow.customer.infrastructure..",
                        "com.meterflow.customer.application..",
                        "com.meterflow.invoicing.domain..",
                        "com.meterflow.invoicing.infrastructure..",
                        "com.meterflow.invoicing.application..",
                        "com.meterflow.livespend..",
                        "com.meterflow.identity..",
                        "com.meterflow.payments..",
                        "com.meterflow.notification..",
                        "com.meterflow.webhook..",
                        "com.meterflow.simulation..",
                        "com.meterflow.reporting.."
                )
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void livespendDomainDoesNotDependOnWebPersistenceOrInfrastructure() {
        noClasses()
                .that().resideInAPackage("com.meterflow.livespend.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework.web..",
                        "jakarta.servlet..",
                        "jakarta.persistence..",
                        "org.springframework.data..",
                        "org.springframework.batch..",
                        "com.meterflow.livespend.infrastructure..",
                        "com.meterflow.livespend.application.."
                )
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void livespendDoesNotAccessUpstreamInternalsOrDownstreamModules() {
        noClasses()
                .that().resideInAPackage("com.meterflow.livespend..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.meterflow.catalogue.domain..",
                        "com.meterflow.catalogue.infrastructure..",
                        "com.meterflow.catalogue.application..",
                        "com.meterflow.metering.domain..",
                        "com.meterflow.metering.infrastructure..",
                        "com.meterflow.metering.application..",
                        "com.meterflow.subscription.domain..",
                        "com.meterflow.subscription.infrastructure..",
                        "com.meterflow.subscription.application..",
                        "com.meterflow.customer.domain..",
                        "com.meterflow.customer.infrastructure..",
                        "com.meterflow.customer.application..",
                        "com.meterflow.invoicing.domain..",
                        "com.meterflow.invoicing.infrastructure..",
                        "com.meterflow.invoicing.application..",
                        "com.meterflow.credits.domain..",
                        "com.meterflow.credits.infrastructure..",
                        "com.meterflow.credits.application..",
                        "com.meterflow.identity..",
                        "com.meterflow.payments..",
                        "com.meterflow.notification..",
                        "com.meterflow.webhook..",
                        "com.meterflow.simulation..",
                        "com.meterflow.reporting.."
                )
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void notificationDoesNotAccessUpstreamInternalsOrDownstreamModules() {
        noClasses()
                .that().resideInAPackage("com.meterflow.notification..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.meterflow.livespend.domain..",
                        "com.meterflow.livespend.infrastructure..",
                        "com.meterflow.livespend.application..",
                        "com.meterflow.payments.domain..",
                        "com.meterflow.payments.infrastructure..",
                        "com.meterflow.payments.application..",
                        "com.meterflow.customer.domain..",
                        "com.meterflow.customer.infrastructure..",
                        "com.meterflow.customer.application..",
                        "com.meterflow.identity..",
                        "com.meterflow.webhook..",
                        "com.meterflow.simulation..",
                        "com.meterflow.reporting.."
                )
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void paymentsDomainDoesNotDependOnWebPersistenceOrInfrastructure() {
        noClasses()
                .that().resideInAPackage("com.meterflow.payments.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework.web..",
                        "jakarta.servlet..",
                        "jakarta.persistence..",
                        "org.springframework.data..",
                        "org.springframework.batch..",
                        "com.meterflow.payments.infrastructure..",
                        "com.meterflow.payments.application.."
                )
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void paymentsDoesNotAccessUpstreamInternalsOrDownstreamModules() {
        noClasses()
                .that().resideInAPackage("com.meterflow.payments..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.meterflow.customer.domain..",
                        "com.meterflow.customer.infrastructure..",
                        "com.meterflow.customer.application..",
                        "com.meterflow.subscription.domain..",
                        "com.meterflow.subscription.infrastructure..",
                        "com.meterflow.subscription.application..",
                        "com.meterflow.invoicing.domain..",
                        "com.meterflow.invoicing.infrastructure..",
                        "com.meterflow.invoicing.application..",
                        "com.meterflow.credits.domain..",
                        "com.meterflow.credits.infrastructure..",
                        "com.meterflow.credits.application..",
                        "com.meterflow.catalogue..",
                        "com.meterflow.metering..",
                        "com.meterflow.livespend..",
                        "com.meterflow.identity..",
                        "com.meterflow.notification..",
                        "com.meterflow.webhook..",
                        "com.meterflow.simulation..",
                        "com.meterflow.reporting.."
                )
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void webhookDomainDoesNotDependOnWebPersistenceOrInfrastructure() {
        noClasses()
                .that().resideInAPackage("com.meterflow.webhook.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework.web..",
                        "jakarta.servlet..",
                        "jakarta.persistence..",
                        "org.springframework.data..",
                        "org.springframework.batch..",
                        "com.meterflow.webhook.infrastructure..",
                        "com.meterflow.webhook.application.."
                )
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void webhookDoesNotAccessUpstreamInternalsOrDownstreamModules() {
        noClasses()
                .that().resideInAPackage("com.meterflow.webhook..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.meterflow.customer.domain..",
                        "com.meterflow.customer.infrastructure..",
                        "com.meterflow.customer.application..",
                        "com.meterflow.invoicing.domain..",
                        "com.meterflow.invoicing.infrastructure..",
                        "com.meterflow.invoicing.application..",
                        "com.meterflow.payments.domain..",
                        "com.meterflow.payments.infrastructure..",
                        "com.meterflow.payments.application..",
                        "com.meterflow.livespend.domain..",
                        "com.meterflow.livespend.infrastructure..",
                        "com.meterflow.livespend.application..",
                        "com.meterflow.catalogue..",
                        "com.meterflow.metering..",
                        "com.meterflow.subscription..",
                        "com.meterflow.credits..",
                        "com.meterflow.identity..",
                        "com.meterflow.notification..",
                        "com.meterflow.simulation..",
                        "com.meterflow.reporting.."
                )
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void simulationDomainDoesNotDependOnWebPersistenceOrInfrastructure() {
        noClasses()
                .that().resideInAPackage("com.meterflow.simulation.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework.web..",
                        "jakarta.servlet..",
                        "jakarta.persistence..",
                        "org.springframework.data..",
                        "org.springframework.batch..",
                        "com.meterflow.simulation.infrastructure..",
                        "com.meterflow.simulation.application.."
                )
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void simulationDoesNotAccessUpstreamInternalsOrFinancialMutationModules() {
        noClasses()
                .that().resideInAPackage("com.meterflow.simulation..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.meterflow.customer.domain..",
                        "com.meterflow.customer.infrastructure..",
                        "com.meterflow.customer.application..",
                        "com.meterflow.catalogue.domain..",
                        "com.meterflow.catalogue.infrastructure..",
                        "com.meterflow.catalogue.application..",
                        "com.meterflow.metering.domain..",
                        "com.meterflow.metering.infrastructure..",
                        "com.meterflow.metering.application..",
                        "com.meterflow.subscription.domain..",
                        "com.meterflow.subscription.infrastructure..",
                        "com.meterflow.subscription.application..",
                        "com.meterflow.invoicing.domain..",
                        "com.meterflow.invoicing.infrastructure..",
                        "com.meterflow.invoicing.application..",
                        "com.meterflow.credits..",
                        "com.meterflow.payments..",
                        "com.meterflow.livespend..",
                        "com.meterflow.identity..",
                        "com.meterflow.notification..",
                        "com.meterflow.webhook..",
                        "com.meterflow.reporting.."
                )
                .allowEmptyShould(true)
                .check(importedClasses);
    }

    @Test
    void reportingDoesNotAccessBusinessModuleInternalPackages() {
        noClasses()
                .that().resideInAPackage("com.meterflow.reporting..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.meterflow.identity.domain..",
                        "com.meterflow.identity.infrastructure..",
                        "com.meterflow.identity.application..",
                        "com.meterflow.customer.domain..",
                        "com.meterflow.customer.infrastructure..",
                        "com.meterflow.customer.application..",
                        "com.meterflow.catalogue.domain..",
                        "com.meterflow.catalogue.infrastructure..",
                        "com.meterflow.catalogue.application..",
                        "com.meterflow.metering.domain..",
                        "com.meterflow.metering.infrastructure..",
                        "com.meterflow.metering.application..",
                        "com.meterflow.subscription.domain..",
                        "com.meterflow.subscription.infrastructure..",
                        "com.meterflow.subscription.application..",
                        "com.meterflow.invoicing.domain..",
                        "com.meterflow.invoicing.infrastructure..",
                        "com.meterflow.invoicing.application..",
                        "com.meterflow.credits.domain..",
                        "com.meterflow.credits.infrastructure..",
                        "com.meterflow.credits.application..",
                        "com.meterflow.livespend.domain..",
                        "com.meterflow.livespend.infrastructure..",
                        "com.meterflow.livespend.application..",
                        "com.meterflow.payments.domain..",
                        "com.meterflow.payments.infrastructure..",
                        "com.meterflow.payments.application..",
                        "com.meterflow.notification.domain..",
                        "com.meterflow.notification.infrastructure..",
                        "com.meterflow.notification.application..",
                        "com.meterflow.webhook.domain..",
                        "com.meterflow.webhook.infrastructure..",
                        "com.meterflow.webhook.application..",
                        "com.meterflow.simulation.domain..",
                        "com.meterflow.simulation.infrastructure..",
                        "com.meterflow.simulation.application.."
                )
                .allowEmptyShould(true)
                .check(importedClasses);
    }
}
