package com.meterflow.reporting.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Real-time organization-scoped operational overview derived strictly from authoritative backend tables.
 */
public record AdminOverviewResponse(
        UUID organizationId,
        long totalCustomers,
        long activeSubscriptions,
        long trialingSubscriptions,
        long pausedSubscriptions,
        long pastDueSubscriptions,
        long suspendedSubscriptions,
        long draftInvoicesCount,
        long finalizedInvoicesCount,
        Map<CurrencyCode, BigDecimal> finalizedInvoicedAmountByCurrency,
        Map<CurrencyCode, BigDecimal> outstandingInvoiceAmountByCurrency,
        Map<CurrencyCode, BigDecimal> availableCreditBalanceByCurrency,
        long succeededPaymentsCount,
        long failedPaymentsCount,
        long requiresReviewPaymentsCount,
        long pastDueAccountsCount,
        long suspendedAccountsCount,
        long activeWebhookEndpointsCount,
        long failedWebhookDeliveriesCount,
        long pendingWebhookDeliveriesCount,
        List<RecentBillingRunItem> recentBillingRuns,
        List<RecentPaymentFailureItem> recentPaymentFailures,
        List<RecentThresholdAlertItem> recentThresholdAlerts,
        Instant generatedAt
) {
    public record RecentBillingRunItem(
            UUID id,
            String status,
            int totalEligible,
            int succeededCount,
            int failedCount,
            int finalizedInvoicesCreated,
            Instant startedAt,
            Instant completedAt
    ) {
    }

    public record RecentPaymentFailureItem(
            UUID id,
            UUID customerId,
            UUID invoiceId,
            BigDecimal amount,
            CurrencyCode currency,
            String failureCode,
            String failureReason,
            Instant createdAt
    ) {
    }

    public record RecentThresholdAlertItem(
            UUID id,
            UUID customerId,
            UUID budgetId,
            int thresholdPercent,
            BigDecimal consumedAmount,
            BigDecimal budgetAmount,
            CurrencyCode currency,
            Instant triggeredAt
    ) {
    }
}
