package com.meterflow;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.CalculatePricingRequest;
import com.meterflow.catalogue.api.ChargeCalculationContext;
import com.meterflow.catalogue.api.ChargeCalculationOutcome;
import com.meterflow.catalogue.api.ChargeCalculator;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.catalogue.api.TierSpec;
import com.meterflow.catalogue.application.MeterFlowPricingProperties;
import com.meterflow.catalogue.application.PricingCalculationService;
import com.meterflow.catalogue.application.PricingMetrics;
import com.meterflow.catalogue.domain.CatalogueErrorCode;
import com.meterflow.catalogue.domain.CatalogueException;
import com.meterflow.catalogue.domain.ChargeCalculatorRegistry;
import com.meterflow.catalogue.domain.FlatFeePricingStrategy;
import com.meterflow.catalogue.domain.PricingCalculationEngine;
import com.meterflow.catalogue.domain.PricingComponentModel;
import com.meterflow.catalogue.domain.PricingConfigurationValidator;
import com.meterflow.catalogue.domain.PricingPlanVersionModel;
import com.meterflow.catalogue.infrastructure.AggregationUsageAdapter;
import com.meterflow.catalogue.infrastructure.PricingPlanVersionStore;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationEntity;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationJpaRepository;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationLineJpaRepository;
import com.meterflow.catalogue.infrastructure.persistence.PricingCalculationTierAllocationJpaRepository;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.MetricCatalogueApi;
import com.meterflow.metering.api.PropertyDataType;
import com.meterflow.metering.api.UsageAggregationQueryApi;
import com.meterflow.metering.api.UsageAggregationResponse;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies QA4 Open/Closed ChargeCalculator extensibility and Phase 4 -> Phase 5 module contract checks.
 */
class PricingExtensionAndContractTest {

    private static final UUID ORG_ID = UUID.fromString("019446b0-0000-7000-8000-000000000010");
    private static final UUID OTHER_ORG_ID = UUID.fromString("019446b0-0000-7000-8000-000000000099");
    private static final UUID CUSTOMER_ID = UUID.fromString("019446b0-0000-7000-8000-000000000020");
    private static final UUID PLAN_ID = UUID.fromString("019446b0-0000-7000-8000-000000000030");
    private static final UUID VERSION_ID = UUID.fromString("019446b0-0000-7000-8000-000000000040");
    private static final UUID COMP_ID = UUID.fromString("019446b0-0000-7000-8000-000000000050");
    private static final UUID METRIC_ID = UUID.fromString("019446b0-0000-7000-8000-000000000060");
    private static final Instant WIN_START = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant WIN_END = Instant.parse("2027-01-01T00:00:00Z");

    @Test
    void customChargeCalculatorRegistersThroughSpringDiWithoutEditingExistingStrategies() {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
            ctx.registerBean(FlatFeePricingStrategy.class);
            ctx.registerBean(CustomPeakSurchargeStrategy.class);
            ctx.registerBean(ChargeCalculatorRegistry.class);
            ctx.registerBean(PricingConfigurationValidator.class);
            ctx.registerBean(PricingCalculationEngine.class);
            ctx.refresh();

            ChargeCalculatorRegistry reg = ctx.getBean(ChargeCalculatorRegistry.class);
            assertThat(reg.supports("FLAT_FEE")).isTrue();
            assertThat(reg.supports("PEAK_SURCHARGE")).isTrue();

            PricingCalculationEngine engine = ctx.getBean(PricingCalculationEngine.class);
            PricingPlanVersionModel planVersion = new PricingPlanVersionModel(
                    VERSION_ID, PLAN_ID, ORG_ID, "CUSTOM_USD", "Custom Extended USD", 1,
                    PricingPlanVersionStatus.PUBLISHED, BillingCycle.MONTHLY, CurrencyCode.USD,
                    null, WIN_START, null, null,
                    List.of(
                            new PricingComponentModel(
                                    UUID.randomUUID(), 1, "Base Fee", null, BuiltInChargeTypes.FLAT_FEE,
                                    null, null, false, true,
                                    new ChargeConfigurationSpec(
                                            CurrencyCode.USD, new BigDecimal("100.00"), null, null, null, null, null, true, Map.of()),
                                    List.of(), null, null),
                            new PricingComponentModel(
                                    UUID.randomUUID(), 2, "Peak Multiplier Surcharge", null, "PEAK_SURCHARGE",
                                    null, null, false, true,
                                    new ChargeConfigurationSpec(
                                            CurrencyCode.USD, null, new BigDecimal("2.50"), null, null, null, null, true,
                                            Map.of("surchargeFactor", "20")),
                                    List.of(), null, null)
                    )
            );

            var period = new com.meterflow.catalogue.api.PricingPeriod(WindowGranularity.MONTHLY, WIN_START, WIN_END);
            var evaluated = engine.calculate(planVersion, CUSTOMER_ID, period, Map.of(), false);
            assertThat(evaluated.finalTotalAmount().amount()).isEqualByComparingTo("150.00");
            assertThat(evaluated.lines()).hasSize(2);
            assertThat(evaluated.lines().get(1).outcome().chargeType()).isEqualTo("PEAK_SURCHARGE");
        }
    }

    @Test
    void phase4ContractAdapterValidatesHappyPathAndRejectsAllMismatchCases() {
        UsageAggregationQueryApi aggQueryApi = mock(UsageAggregationQueryApi.class);
        MetricCatalogueApi metricApi = mock(MetricCatalogueApi.class);
        PricingPlanVersionStore versionStore = mock(PricingPlanVersionStore.class);
        PricingCalculationJpaRepository calcRepo = mock(PricingCalculationJpaRepository.class);
        PricingCalculationLineJpaRepository lineRepo = mock(PricingCalculationLineJpaRepository.class);
        PricingCalculationTierAllocationJpaRepository tierRepo = mock(PricingCalculationTierAllocationJpaRepository.class);
        ClockProvider clockProvider = () -> Instant.parse("2026-12-15T12:00:00Z");

        AggregationUsageAdapter adapter = new AggregationUsageAdapter(aggQueryApi, metricApi);
        ChargeCalculatorRegistry reg = new ChargeCalculatorRegistry(List.of(new com.meterflow.catalogue.domain.PerUnitPricingStrategy()));
        PricingConfigurationValidator validator = new PricingConfigurationValidator(reg);
        PricingCalculationEngine engine = new PricingCalculationEngine(reg, validator);
        PricingMetrics metrics = new PricingMetrics(new SimpleMeterRegistry());
        PricingCalculationService service = new PricingCalculationService(
                versionStore,
                adapter,
                engine,
                calcRepo,
                lineRepo,
                tierRepo,
                mock(com.meterflow.catalogue.application.CatalogueOrganizationContextResolver.class),
                mock(AuditRecorder.class),
                clockProvider,
                metrics,
                new MeterFlowPricingProperties(false, Duration.ofSeconds(60), false)
        );

        PricingPlanVersionModel versionModel = new PricingPlanVersionModel(
                VERSION_ID, PLAN_ID, ORG_ID, "API_USD", "API USD", 1,
                PricingPlanVersionStatus.PUBLISHED, BillingCycle.MONTHLY, CurrencyCode.USD,
                null, WIN_START, null, null,
                List.of(new PricingComponentModel(
                        COMP_ID, 1, "API Calls", null, BuiltInChargeTypes.PER_UNIT,
                        METRIC_ID, "API_REQUESTS", false, true,
                        new ChargeConfigurationSpec(
                                CurrencyCode.USD, null, new BigDecimal("0.01"), null, null, null, null, true, Map.of()),
                        List.of(), null, null))
        );
        when(versionStore.loadPlanVersion(ORG_ID, VERSION_ID)).thenReturn(versionModel);
        when(versionStore.persistCalculation(any(), any(), any())).thenAnswer(inv -> {
            com.meterflow.catalogue.domain.PricingPlanEvaluationResult eval = inv.getArgument(0);
            return new PricingCalculationEntity(
                    UUID.randomUUID(), eval.organizationId(), eval.customerId(), eval.pricingPlanId(),
                    eval.pricingPlanVersionId(), eval.planCode(), eval.planName(), eval.versionNumber(),
                    eval.currency(), eval.pricingPeriod().granularity(), eval.pricingPeriod().windowStart(),
                    eval.pricingPeriod().windowEnd(), eval.subtotalBeforeCommitment().amount(),
                    eval.planMinimumCommitmentAmount(), eval.commitmentTopUpAmount().amount(),
                    eval.preRoundingTotal(), eval.finalTotalAmount().amount(), eval.roundingMode(),
                    eval.traceSummary(), ORG_ID, WIN_END);
        });

        CalculatePricingRequest request = new CalculatePricingRequest(
                CUSTOMER_ID, VERSION_ID, WindowGranularity.MONTHLY, WIN_START, WIN_END, CurrencyCode.USD, null, null);

        // 1. Valid aggregation result
        UUID aggId = UUID.randomUUID();
        when(aggQueryApi.findAggregation(ORG_ID, CUSTOMER_ID, METRIC_ID, WindowGranularity.MONTHLY, WIN_START, WIN_END))
                .thenReturn(Optional.of(new UsageAggregationResponse(
                        aggId, ORG_ID, CUSTOMER_ID, METRIC_ID, "API_REQUESTS", AggregationType.SUM,
                        WindowGranularity.MONTHLY, WIN_START, WIN_END, new BigDecimal("250"),
                        null, null, 25, 3L, 25L, WIN_START, WIN_END, null, null, WIN_END)));

        PricingCalculationTraceResponse happy = service.evaluateDryRun(ORG_ID, request, false);
        assertThat(happy.finalTotalAmount()).isEqualByComparingTo("2.50");
        assertThat(happy.lines()).hasSize(1);
        assertThat(happy.lines().get(0).aggregationId()).isEqualTo(aggId);
        assertThat(happy.lines().get(0).aggregationRevision()).isEqualTo(3L);

        // 2. Missing aggregation result
        when(aggQueryApi.findAggregation(ORG_ID, CUSTOMER_ID, METRIC_ID, WindowGranularity.MONTHLY, WIN_START, WIN_END))
                .thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.evaluateDryRun(ORG_ID, request, false))
                .isInstanceOf(CatalogueException.class)
                .extracting(ex -> ((CatalogueException) ex).getErrorCode())
                .isEqualTo(CatalogueErrorCode.USAGE_AGGREGATION_NOT_FOUND);

        // 3. Metric mismatch
        when(aggQueryApi.findAggregation(ORG_ID, CUSTOMER_ID, METRIC_ID, WindowGranularity.MONTHLY, WIN_START, WIN_END))
                .thenReturn(Optional.of(new UsageAggregationResponse(
                        aggId, ORG_ID, CUSTOMER_ID, UUID.randomUUID(), "OTHER_METRIC", AggregationType.SUM,
                        WindowGranularity.MONTHLY, WIN_START, WIN_END, new BigDecimal("250"),
                        null, null, 1, 1L, 1L, WIN_START, WIN_END, null, null, WIN_END)));
        assertThatThrownBy(() -> service.evaluateDryRun(ORG_ID, request, false))
                .isInstanceOf(CatalogueException.class)
                .extracting(ex -> ((CatalogueException) ex).getErrorCode())
                .isEqualTo(CatalogueErrorCode.AGGREGATION_CONTRACT_MISMATCH);

        // 4. Window mismatch
        when(aggQueryApi.findAggregation(ORG_ID, CUSTOMER_ID, METRIC_ID, WindowGranularity.MONTHLY, WIN_START, WIN_END))
                .thenReturn(Optional.of(new UsageAggregationResponse(
                        aggId, ORG_ID, CUSTOMER_ID, METRIC_ID, "API_REQUESTS", AggregationType.SUM,
                        WindowGranularity.DAILY, WIN_START, WIN_START.plusSeconds(86400), new BigDecimal("250"),
                        null, null, 1, 1L, 1L, WIN_START, WIN_START, null, null, WIN_END)));
        assertThatThrownBy(() -> service.evaluateDryRun(ORG_ID, request, false))
                .isInstanceOf(CatalogueException.class)
                .extracting(ex -> ((CatalogueException) ex).getErrorCode())
                .isEqualTo(CatalogueErrorCode.AGGREGATION_CONTRACT_MISMATCH);

        // 5. Tenant mismatch
        when(aggQueryApi.findAggregation(ORG_ID, CUSTOMER_ID, METRIC_ID, WindowGranularity.MONTHLY, WIN_START, WIN_END))
                .thenReturn(Optional.of(new UsageAggregationResponse(
                        aggId, OTHER_ORG_ID, CUSTOMER_ID, METRIC_ID, "API_REQUESTS", AggregationType.SUM,
                        WindowGranularity.MONTHLY, WIN_START, WIN_END, new BigDecimal("250"),
                        null, null, 1, 1L, 1L, WIN_START, WIN_END, null, null, WIN_END)));
        assertThatThrownBy(() -> service.evaluateDryRun(ORG_ID, request, false))
                .isInstanceOf(CatalogueException.class)
                .extracting(ex -> ((CatalogueException) ex).getErrorCode())
                .isEqualTo(CatalogueErrorCode.AGGREGATION_CONTRACT_MISMATCH);

        // 6. Unsupported non-numeric LATEST_VALUE representation
        when(aggQueryApi.findAggregation(ORG_ID, CUSTOMER_ID, METRIC_ID, WindowGranularity.MONTHLY, WIN_START, WIN_END))
                .thenReturn(Optional.of(new UsageAggregationResponse(
                        aggId, ORG_ID, CUSTOMER_ID, METRIC_ID, "API_REQUESTS", AggregationType.LATEST_VALUE,
                        WindowGranularity.MONTHLY, WIN_START, WIN_END, null,
                        "enterprise-tier", PropertyDataType.STRING, 1, 1L, 1L, WIN_START, WIN_END, WIN_END, UUID.randomUUID(), WIN_END)));
        assertThatThrownBy(() -> service.evaluateDryRun(ORG_ID, request, false))
                .isInstanceOf(CatalogueException.class)
                .extracting(ex -> ((CatalogueException) ex).getErrorCode())
                .isEqualTo(CatalogueErrorCode.UNSUPPORTED_AGGREGATION_QUANTITY);
    }

    @Component
    static class CustomPeakSurchargeStrategy implements ChargeCalculator {

        @Override
        public String supportedChargeType() {
            return "PEAK_SURCHARGE";
        }

        @Override
        public void validateConfiguration(ChargeConfigurationSpec configuration, List<TierSpec> tiers) {
            if (configuration.unitPrice() == null || !configuration.customConfig().containsKey("surchargeFactor")) {
                throw new CatalogueException(
                        CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                        "PEAK_SURCHARGE requires unitPrice and surchargeFactor"
                );
            }
        }

        @Override
        public ChargeCalculationOutcome calculate(ChargeCalculationContext context) {
            BigDecimal base = context.configuration().unitPrice();
            BigDecimal factor = new BigDecimal(context.configuration().customConfig().get("surchargeFactor").toString());
            BigDecimal rawAmount = base.multiply(factor, Money.INTERMEDIATE_CONTEXT);
            return ChargeCalculationOutcome.builder()
                    .componentId(context.componentId())
                    .componentName(context.componentName())
                    .chargeType(supportedChargeType())
                    .preRoundingAmount(rawAmount)
                    .finalAmount(Money.ofNonNegative(rawAmount, context.currency()))
                    .formulaSummary(base + " * " + factor + " " + context.currency())
                    .build();
        }
    }
}
