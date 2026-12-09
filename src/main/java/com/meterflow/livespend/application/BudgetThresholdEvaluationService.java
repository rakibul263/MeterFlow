package com.meterflow.livespend.application;

import com.meterflow.livespend.api.AlertDeliveryStatus;
import com.meterflow.livespend.api.BudgetConsumptionSummaryResponse;
import com.meterflow.livespend.api.BudgetPeriodType;
import com.meterflow.livespend.api.BudgetScope;
import com.meterflow.livespend.api.BudgetThresholdProgressResponse;
import com.meterflow.livespend.api.BudgetThresholdReachedEvent;
import com.meterflow.livespend.api.MetricSpendBreakdownItem;
import com.meterflow.livespend.domain.BudgetThresholdCalculator;
import com.meterflow.livespend.infrastructure.persistence.BudgetThresholdAlertEntity;
import com.meterflow.livespend.infrastructure.persistence.BudgetThresholdAlertJpaRepository;
import com.meterflow.livespend.infrastructure.persistence.CustomerBudgetEntity;
import com.meterflow.livespend.infrastructure.persistence.CustomerBudgetJpaRepository;
import com.meterflow.livespend.infrastructure.persistence.JdbcBudgetAlertStore;
import com.meterflow.livespend.infrastructure.persistence.SpendEstimateEntity;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.OutboxCommand;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.api.UuidV7Generator;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Evaluates active customer/subscription/metric budgets against current pre-tax accrued spend,
 * publishes newly crossed threshold alerts in strictly ascending order with durable PostgreSQL
 * deduplication, and emits atomic transactional outbox + Spring Modulith events.
 */
@Service
public class BudgetThresholdEvaluationService {

    public static final String CONSUMPTION_BASIS = "PRE_TAX_ACCRUED_SPEND";
    public static final String OUTBOX_AGGREGATE_TYPE = "BUDGET_ALERT";
    public static final String OUTBOX_EVENT_TYPE = "usage.threshold_reached";

    private final CustomerBudgetJpaRepository budgetRepository;
    private final BudgetThresholdAlertJpaRepository alertRepository;
    private final JdbcBudgetAlertStore alertStore;
    private final BudgetThresholdCalculator thresholdCalculator;
    private final OutboxWriter outboxWriter;
    private final ApplicationEventPublisher eventPublisher;
    private final ClockProvider clockProvider;
    private final LiveSpendMetrics metrics;

    public BudgetThresholdEvaluationService(
            CustomerBudgetJpaRepository budgetRepository,
            BudgetThresholdAlertJpaRepository alertRepository,
            JdbcBudgetAlertStore alertStore,
            BudgetThresholdCalculator thresholdCalculator,
            OutboxWriter outboxWriter,
            ApplicationEventPublisher eventPublisher,
            ClockProvider clockProvider,
            LiveSpendMetrics metrics
    ) {
        this.budgetRepository = budgetRepository;
        this.alertRepository = alertRepository;
        this.alertStore = alertStore;
        this.thresholdCalculator = thresholdCalculator;
        this.outboxWriter = outboxWriter;
        this.eventPublisher = eventPublisher;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public List<BudgetConsumptionSummaryResponse> evaluateAndBuildSummaries(
            UUID organizationId,
            UUID customerId,
            UUID focusSubscriptionId,
            List<SpendEstimateEntity> activeCustomerEstimates,
            boolean triggerAlerts
    ) {
        List<CustomerBudgetEntity> activeBudgets = budgetRepository
                .findByOrganizationIdAndCustomerIdAndActiveTrueOrderByCreatedAtAscIdAsc(organizationId, customerId);
        if (activeBudgets.isEmpty()) {
            return List.of();
        }

        Instant now = clockProvider.now();
        List<BudgetConsumptionSummaryResponse> summaries = new ArrayList<>();

        for (CustomerBudgetEntity budget : activeBudgets) {
            if (focusSubscriptionId != null
                    && budget.getSubscriptionId() != null
                    && !budget.getSubscriptionId().equals(focusSubscriptionId)) {
                continue;
            }
            summaries.add(evaluateSingleBudget(budget, activeCustomerEstimates, now, triggerAlerts));
        }
        return summaries;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public BudgetConsumptionSummaryResponse evaluateSingleBudget(
            CustomerBudgetEntity budget,
            List<SpendEstimateEntity> activeCustomerEstimates,
            Instant evaluationTime,
            boolean triggerAlerts
    ) {
        PeriodWindow periodWindow = resolvePeriodWindow(budget, activeCustomerEstimates, evaluationTime);
        BigDecimal consumed = resolveConsumedAmount(budget, activeCustomerEstimates, periodWindow);
        BigDecimal percentage = thresholdCalculator.computeConsumptionPercentage(consumed, budget.getBudgetAmount());
        BigDecimal remaining = thresholdCalculator.computeRemainingBudget(
                budget.getBudgetAmount(), consumed, budget.getCurrency());

        Map<Integer, BudgetThresholdAlertEntity> triggeredByPct = new LinkedHashMap<>();
        for (BudgetThresholdAlertEntity existing : alertRepository
                .findByBudgetIdAndBillingPeriodKeyOrderByThresholdPercentAsc(budget.getId(), periodWindow.periodKey())) {
            triggeredByPct.put(existing.getThresholdPercent(), existing);
        }

        Map<Integer, Instant> freshlyTriggeredTimes = new LinkedHashMap<>();
        Map<Integer, BigDecimal> freshlyTriggeredPcts = new LinkedHashMap<>();

        if (triggerAlerts && budget.isActive()) {
            List<Integer> newlyCrossed = thresholdCalculator.findCrossedThresholdsAscending(
                    budget.getThresholds(), percentage, triggeredByPct.keySet());

            for (Integer thresholdPct : newlyCrossed) {
                UUID alertId = UuidV7Generator.next();
                UUID outboxRef = alertId;
                try {
                    Optional<UUID> inserted = alertStore.tryInsertAlert(
                            alertId,
                            budget.getOrganizationId(),
                            budget.getCustomerId(),
                            budget.getId(),
                            budget.getSubscriptionId(),
                            budget.getMetricId(),
                            periodWindow.periodKey(),
                            periodWindow.periodStart(),
                            periodWindow.periodEnd(),
                            thresholdPct,
                            consumed,
                            budget.getBudgetAmount(),
                            percentage,
                            budget.getCurrency(),
                            AlertDeliveryStatus.PUBLISHED,
                            outboxRef,
                            evaluationTime
                    );

                    if (inserted.isPresent()) {
                        metrics.recordThresholdCrossing();

                        Map<String, Object> payload = new LinkedHashMap<>();
                        payload.put("alertId", alertId.toString());
                        payload.put("organizationId", budget.getOrganizationId().toString());
                        payload.put("customerId", budget.getCustomerId().toString());
                        payload.put("budgetId", budget.getId().toString());
                        payload.put("budgetName", budget.getName());
                        payload.put("scope", budget.getScope().name());
                        if (budget.getSubscriptionId() != null) {
                            payload.put("subscriptionId", budget.getSubscriptionId().toString());
                        }
                        if (budget.getMetricId() != null) {
                            payload.put("metricId", budget.getMetricId().toString());
                        }
                        payload.put("billingPeriodKey", periodWindow.periodKey());
                        payload.put("periodStart", periodWindow.periodStart().toString());
                        payload.put("periodEnd", periodWindow.periodEnd().toString());
                        payload.put("thresholdPercent", thresholdPct);
                        payload.put("consumedAmount", consumed.toPlainString());
                        payload.put("budgetAmount", budget.getBudgetAmount().toPlainString());
                        payload.put("consumptionPercentage", percentage.toPlainString());
                        payload.put("currency", budget.getCurrency().name());
                        payload.put("triggeredAt", evaluationTime.toString());

                        outboxWriter.enqueue(new OutboxCommand(
                                OUTBOX_AGGREGATE_TYPE,
                                alertId,
                                OUTBOX_EVENT_TYPE,
                                payload
                        ));

                        eventPublisher.publishEvent(new BudgetThresholdReachedEvent(
                                alertId,
                                budget.getOrganizationId(),
                                budget.getCustomerId(),
                                budget.getId(),
                                budget.getName(),
                                budget.getScope(),
                                budget.getSubscriptionId(),
                                budget.getMetricId(),
                                periodWindow.periodKey(),
                                periodWindow.periodStart(),
                                periodWindow.periodEnd(),
                                thresholdPct,
                                consumed,
                                budget.getBudgetAmount(),
                                percentage,
                                budget.getCurrency(),
                                evaluationTime,
                                outboxRef
                        ));

                        metrics.recordAlertPublished();
                        freshlyTriggeredTimes.put(thresholdPct, evaluationTime);
                        freshlyTriggeredPcts.put(thresholdPct, percentage);
                    }
                } catch (RuntimeException ex) {
                    metrics.recordAlertFailed();
                    throw ex;
                }
            }
        }

        List<BudgetThresholdProgressResponse> thresholdStates = budget.getThresholds().stream()
                .distinct()
                .sorted()
                .map(threshold -> {
                    BudgetThresholdAlertEntity existing = triggeredByPct.get(threshold);
                    if (existing != null) {
                        return new BudgetThresholdProgressResponse(
                                threshold,
                                true,
                                existing.getTriggeredAt(),
                                existing.getConsumptionPercent()
                        );
                    }
                    if (freshlyTriggeredTimes.containsKey(threshold)) {
                        return new BudgetThresholdProgressResponse(
                                threshold,
                                true,
                                freshlyTriggeredTimes.get(threshold),
                                freshlyTriggeredPcts.get(threshold)
                        );
                    }
                    return new BudgetThresholdProgressResponse(threshold, false, null, null);
                })
                .toList();

        return new BudgetConsumptionSummaryResponse(
                budget.getId(),
                budget.getName(),
                budget.getScope(),
                budget.getSubscriptionId(),
                budget.getMetricId(),
                budget.getBudgetAmount(),
                consumed,
                remaining,
                percentage,
                budget.getCurrency(),
                periodWindow.periodKey(),
                CONSUMPTION_BASIS,
                thresholdStates
        );
    }

    private PeriodWindow resolvePeriodWindow(
            CustomerBudgetEntity budget,
            List<SpendEstimateEntity> estimates,
            Instant now
    ) {
        if (budget.getPeriodType() == BudgetPeriodType.BILLING_PERIOD) {
            Optional<SpendEstimateEntity> matched = Optional.empty();
            if (budget.getSubscriptionId() != null) {
                matched = estimates.stream()
                        .filter(e -> e.getSubscriptionId().equals(budget.getSubscriptionId()))
                        .findFirst();
            } else {
                matched = estimates.stream()
                        .filter(e -> e.getCurrency() == budget.getCurrency())
                        .findFirst();
            }
            if (matched.isPresent()) {
                SpendEstimateEntity e = matched.get();
                return new PeriodWindow(
                        "SUB:" + e.getSubscriptionPeriodId(),
                        e.getBillingPeriodStart(),
                        e.getBillingPeriodEnd()
                );
            }
        }

        ZonedDateTime zdt = ZonedDateTime.ofInstant(now, ZoneOffset.UTC);
        ZonedDateTime monthStart = zdt.withDayOfMonth(1).truncatedTo(ChronoUnit.DAYS);
        ZonedDateTime monthEnd = monthStart.plusMonths(1);
        String key = "CAL:" + monthStart.getYear() + "-" + String.format("%02d", monthStart.getMonthValue());
        return new PeriodWindow(key, monthStart.toInstant(), monthEnd.toInstant());
    }

    private BigDecimal resolveConsumedAmount(
            CustomerBudgetEntity budget,
            List<SpendEstimateEntity> estimates,
            PeriodWindow window
    ) {
        CurrencyCode currency = budget.getCurrency();
        Money total = Money.zero(currency);

        for (SpendEstimateEntity est : estimates) {
            if (est.getCurrency() != currency) {
                continue;
            }
            if (budget.getSubscriptionId() != null && !budget.getSubscriptionId().equals(est.getSubscriptionId())) {
                continue;
            }
            if (budget.getPeriodType() == BudgetPeriodType.BILLING_PERIOD
                    && !("SUB:" + est.getSubscriptionPeriodId()).equals(window.periodKey())) {
                continue;
            }
            if (budget.getPeriodType() == BudgetPeriodType.MONTHLY
                    && (est.getBillingPeriodEnd().isBefore(window.periodStart())
                    || !est.getBillingPeriodStart().isBefore(window.periodEnd()))) {
                continue;
            }

            if (budget.getScope() == BudgetScope.METRIC && budget.getMetricId() != null) {
                for (MetricSpendBreakdownItem item : est.getMetricBreakdown()) {
                    if (budget.getMetricId().equals(item.metricId()) && item.estimatedCharge() != null) {
                        total = total.add(Money.of(item.estimatedCharge(), currency));
                    }
                }
            } else {
                BigDecimal subSpend = thresholdCalculator.clampConsumedAmount(est.getEstimatedPreTaxAmount(), currency);
                total = total.add(Money.of(subSpend, currency));
            }
        }
        return thresholdCalculator.clampConsumedAmount(total.amount(), currency);
    }

    private record PeriodWindow(String periodKey, Instant periodStart, Instant periodEnd) {
    }
}
