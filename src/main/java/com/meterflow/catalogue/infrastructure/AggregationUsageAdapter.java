package com.meterflow.catalogue.infrastructure;

import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.PricingPeriod;
import com.meterflow.catalogue.api.ResolvedUsageInput;
import com.meterflow.catalogue.domain.CatalogueErrorCode;
import com.meterflow.catalogue.domain.CatalogueException;
import com.meterflow.catalogue.domain.ChargeCalculatorRegistry;
import com.meterflow.catalogue.domain.PricingComponentModel;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.MetricCatalogueApi;
import com.meterflow.metering.api.MetricResponse;
import com.meterflow.metering.api.PropertyDataType;
import com.meterflow.metering.api.UsageAggregationQueryApi;
import com.meterflow.metering.api.UsageAggregationResponse;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Adapter integrating Phase 4 {@link UsageAggregationQueryApi} and {@link MetricCatalogueApi}
 * while enforcing tenant, customer, metric, window, and numeric quantity contract invariants.
 */
@Component
public class AggregationUsageAdapter {

    private final UsageAggregationQueryApi aggregationQueryApi;
    private final MetricCatalogueApi metricCatalogueApi;

    public AggregationUsageAdapter(
            UsageAggregationQueryApi aggregationQueryApi,
            MetricCatalogueApi metricCatalogueApi
    ) {
        this.aggregationQueryApi = aggregationQueryApi;
        this.metricCatalogueApi = metricCatalogueApi;
    }

    public MetricReference resolveMetricReference(UUID organizationId, UUID metricId, String metricCode) {
        if (metricId != null) {
            MetricResponse metric = metricCatalogueApi.findByOrganizationAndId(organizationId, metricId)
                    .orElseThrow(() -> new CatalogueException(
                            CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                            "Referenced billable metric was not found in organization."
                    ));
            if (metricCode != null && !metricCode.isBlank()
                    && !metric.code().equalsIgnoreCase(metricCode.trim())) {
                throw new CatalogueException(
                        CatalogueErrorCode.AGGREGATION_CONTRACT_MISMATCH,
                        "Provided metricCode '" + metricCode + "' does not match metric definition '" + metric.code() + "'."
                );
            }
            return new MetricReference(metric.id(), metric.code());
        }
        if (metricCode != null && !metricCode.isBlank()) {
            MetricResponse metric = metricCatalogueApi.findActiveByOrganizationAndCode(organizationId, metricCode.trim())
                    .orElseThrow(() -> new CatalogueException(
                            CatalogueErrorCode.INVALID_PRICING_CONFIGURATION,
                            "Active billable metric with code '" + metricCode + "' was not found in organization."
                    ));
            return new MetricReference(metric.id(), metric.code());
        }
        return null;
    }

    public ResolvedUsageInput resolveComponentUsage(
            UUID organizationId,
            UUID customerId,
            PricingComponentModel component,
            PricingPeriod period,
            UUID explicitAggregationId
    ) {
        String normalizedType = ChargeCalculatorRegistry.normalizeKey(component.chargeType());
        if (BuiltInChargeTypes.FLAT_FEE.equals(normalizedType)
                || (component.metricId() == null && (component.metricCode() == null || component.metricCode().isBlank()))) {
            return null;
        }

        UUID targetMetricId = component.metricId();
        String targetMetricCode = component.metricCode();
        if (targetMetricId == null) {
            MetricReference ref = resolveMetricReference(organizationId, null, targetMetricCode);
            targetMetricId = ref.metricId();
            targetMetricCode = ref.metricCode();
        }

        final UUID metricIdForQuery = targetMetricId;
        UsageAggregationResponse aggregation = explicitAggregationId != null
                ? aggregationQueryApi.findAggregationById(organizationId, explicitAggregationId)
                        .orElseThrow(() -> new CatalogueException(
                                CatalogueErrorCode.USAGE_AGGREGATION_NOT_FOUND,
                                "Aggregation result '" + explicitAggregationId + "' was not found in organization."
                        ))
                : aggregationQueryApi.findAggregation(
                                organizationId,
                                customerId,
                                metricIdForQuery,
                                period.granularity(),
                                period.windowStart(),
                                period.windowEnd())
                        .orElseThrow(() -> new CatalogueException(
                                CatalogueErrorCode.USAGE_AGGREGATION_NOT_FOUND,
                                "No Phase 4 usage aggregation found for customer=" + customerId
                                        + ", metricId=" + metricIdForQuery
                                        + ", window=[" + period.windowStart() + ", " + period.windowEnd() + ")."
                        ));

        validateContractMatch(organizationId, customerId, targetMetricId, targetMetricCode, period, aggregation);
        BigDecimal numericQuantity = extractNumericQuantity(aggregation);

        return new ResolvedUsageInput(
                aggregation.metricId(),
                aggregation.metricCode(),
                aggregation.id(),
                aggregation.resultRevision(),
                aggregation.aggregationType(),
                numericQuantity
        );
    }

    private void validateContractMatch(
            UUID organizationId,
            UUID customerId,
            UUID expectedMetricId,
            String expectedMetricCode,
            PricingPeriod expectedPeriod,
            UsageAggregationResponse agg
    ) {
        if (agg.organizationId() == null || !agg.organizationId().equals(organizationId)) {
            throw new CatalogueException(
                    CatalogueErrorCode.AGGREGATION_CONTRACT_MISMATCH,
                    "Usage aggregation tenant does not match authorized organization."
            );
        }
        if (agg.customerId() == null || !agg.customerId().equals(customerId)) {
            throw new CatalogueException(
                    CatalogueErrorCode.AGGREGATION_CONTRACT_MISMATCH,
                    "Usage aggregation customerId=" + agg.customerId() + " does not match target customerId=" + customerId + "."
            );
        }
        if (expectedMetricId != null && (agg.metricId() == null || !agg.metricId().equals(expectedMetricId))) {
            throw new CatalogueException(
                    CatalogueErrorCode.AGGREGATION_CONTRACT_MISMATCH,
                    "Usage aggregation metricId=" + agg.metricId() + " does not match pricing component metricId=" + expectedMetricId + "."
            );
        }
        if (expectedMetricCode != null && (agg.metricCode() == null || !agg.metricCode().equalsIgnoreCase(expectedMetricCode))) {
            throw new CatalogueException(
                    CatalogueErrorCode.AGGREGATION_CONTRACT_MISMATCH,
                    "Usage aggregation metricCode='" + agg.metricCode() + "' does not match component metricCode='" + expectedMetricCode + "'."
            );
        }
        if (agg.granularity() != expectedPeriod.granularity()
                || agg.windowStart() == null
                || agg.windowEnd() == null
                || !agg.windowStart().equals(expectedPeriod.windowStart())
                || !agg.windowEnd().equals(expectedPeriod.windowEnd())) {
            throw new CatalogueException(
                    CatalogueErrorCode.AGGREGATION_CONTRACT_MISMATCH,
                    "Usage aggregation window [" + agg.windowStart() + ", " + agg.windowEnd() + ", " + agg.granularity()
                            + "] does not match calculation window [" + expectedPeriod.windowStart() + ", "
                            + expectedPeriod.windowEnd() + ", " + expectedPeriod.granularity() + "]."
            );
        }
    }

    private BigDecimal extractNumericQuantity(UsageAggregationResponse agg) {
        if (agg.aggregationType() == null) {
            throw new CatalogueException(
                    CatalogueErrorCode.UNSUPPORTED_AGGREGATION_QUANTITY,
                    "Aggregation type cannot be null."
            );
        }
        if (agg.latestValueType() != null && agg.latestValueType() != PropertyDataType.NUMBER) {
            throw new CatalogueException(
                    CatalogueErrorCode.UNSUPPORTED_AGGREGATION_QUANTITY,
                    "Aggregation holds non-numeric value type " + agg.latestValueType() + " which cannot be priced numerically."
            );
        }
        if (agg.aggregatedValue() == null) {
            if (agg.eventCount() == 0
                    && (agg.aggregationType() == AggregationType.MAXIMUM
                    || agg.aggregationType() == AggregationType.LATEST_VALUE)) {
                return BigDecimal.ZERO;
            }
            throw new CatalogueException(
                    CatalogueErrorCode.UNSUPPORTED_AGGREGATION_QUANTITY,
                    "Usage aggregation has no numeric aggregatedValue (type=" + agg.aggregationType()
                            + ", eventCount=" + agg.eventCount() + ")."
            );
        }
        if (agg.aggregatedValue().compareTo(BigDecimal.ZERO) < 0) {
            throw new CatalogueException(
                    CatalogueErrorCode.QUANTITY_INVALID,
                    "Negative aggregated quantity is not supported for pricing: " + agg.aggregatedValue()
            );
        }
        return agg.aggregatedValue();
    }

    public record MetricReference(UUID metricId, String metricCode) {
    }
}
