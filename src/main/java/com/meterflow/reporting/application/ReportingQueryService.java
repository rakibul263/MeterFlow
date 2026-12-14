package com.meterflow.reporting.application;

import com.meterflow.credits.api.CreditAccountResponse;
import com.meterflow.credits.api.CreditQueryApi;
import com.meterflow.invoicing.api.InvoiceQueryApi;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.livespend.api.BudgetResponse;
import com.meterflow.livespend.api.LiveSpendEstimateResponse;
import com.meterflow.livespend.api.LiveSpendQueryApi;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.notification.api.NotificationQueryApi;
import com.meterflow.payments.api.CustomerPaymentAccountResponse;
import com.meterflow.payments.api.PaymentQueryApi;
import com.meterflow.reporting.api.AdminOverviewResponse;
import com.meterflow.reporting.api.Customer360Response;
import com.meterflow.reporting.api.CustomerDirectoryItemResponse;
import com.meterflow.reporting.api.CustomerPortalOverviewResponse;
import com.meterflow.reporting.api.ReportingQueryApi;
import com.meterflow.reporting.api.UsageSeriesPointResponse;
import com.meterflow.reporting.infrastructure.ReportingJdbcRepository;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.exception.MeterFlowException;
import com.meterflow.subscription.api.SubscriptionQueryApi;
import com.meterflow.subscription.api.SubscriptionResponse;
import com.meterflow.subscription.api.SubscriptionStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ReportingQueryService implements ReportingQueryApi {

    private final ReportingContextResolver contextResolver;
    private final ReportingJdbcRepository jdbcRepository;
    private final SubscriptionQueryApi subscriptionQueryApi;
    private final InvoiceQueryApi invoiceQueryApi;
    private final PaymentQueryApi paymentQueryApi;
    private final CreditQueryApi creditQueryApi;
    private final LiveSpendQueryApi liveSpendQueryApi;
    private final NotificationQueryApi notificationQueryApi;
    private final ClockProvider clockProvider;

    public ReportingQueryService(
            ReportingContextResolver contextResolver,
            ReportingJdbcRepository jdbcRepository,
            SubscriptionQueryApi subscriptionQueryApi,
            InvoiceQueryApi invoiceQueryApi,
            PaymentQueryApi paymentQueryApi,
            CreditQueryApi creditQueryApi,
            LiveSpendQueryApi liveSpendQueryApi,
            NotificationQueryApi notificationQueryApi,
            ClockProvider clockProvider
    ) {
        this.contextResolver = contextResolver;
        this.jdbcRepository = jdbcRepository;
        this.subscriptionQueryApi = subscriptionQueryApi;
        this.invoiceQueryApi = invoiceQueryApi;
        this.paymentQueryApi = paymentQueryApi;
        this.creditQueryApi = creditQueryApi;
        this.liveSpendQueryApi = liveSpendQueryApi;
        this.notificationQueryApi = notificationQueryApi;
        this.clockProvider = clockProvider;
    }

    @Transactional(readOnly = true)
    public AdminOverviewResponse getAdminOverview(String orgHeader) {
        var tenant = contextResolver.resolveAdminReporting(orgHeader);
        return getAdminOverview(tenant.organizationId());
    }

    @Override
    @Transactional(readOnly = true)
    public AdminOverviewResponse getAdminOverview(UUID organizationId) {
        long totalCustomers = jdbcRepository.countDistinctCustomers(organizationId);
        Map<String, Long> subCounts = jdbcRepository.countSubscriptionsByStatus(organizationId);
        Map<String, Long> invCounts = jdbcRepository.countInvoicesByStatus(organizationId);
        Map<CurrencyCode, BigDecimal> finalizedByCur = jdbcRepository.sumFinalizedInvoicesByCurrency(organizationId);
        Map<CurrencyCode, BigDecimal> outstandingByCur = jdbcRepository.sumOutstandingPayablesByCurrency(organizationId, null);
        Map<CurrencyCode, BigDecimal> creditsByCur = jdbcRepository.sumAvailableCreditsByCurrency(organizationId);
        Map<String, Long> payCounts = jdbcRepository.countPaymentsByStatus(organizationId);
        Map<String, Long> acctCounts = jdbcRepository.countAccountsByPaymentStatus(organizationId);
        long activeEndpoints = jdbcRepository.countActiveWebhookEndpoints(organizationId);
        Map<String, Long> whCounts = jdbcRepository.countWebhookDeliveriesByStatus(organizationId);

        long pendingWh = whCounts.getOrDefault("PENDING", 0L)
                + whCounts.getOrDefault("RETRY_SCHEDULED", 0L)
                + whCounts.getOrDefault("PROCESSING", 0L);

        return new AdminOverviewResponse(
                organizationId,
                totalCustomers,
                subCounts.getOrDefault("ACTIVE", 0L),
                subCounts.getOrDefault("TRIALING", 0L),
                subCounts.getOrDefault("PAUSED", 0L),
                subCounts.getOrDefault("PAST_DUE", 0L),
                subCounts.getOrDefault("SUSPENDED", 0L),
                invCounts.getOrDefault("DRAFT", 0L),
                invCounts.getOrDefault("FINALIZED", 0L),
                finalizedByCur,
                outstandingByCur,
                creditsByCur,
                payCounts.getOrDefault("SUCCEEDED", 0L),
                payCounts.getOrDefault("FAILED", 0L),
                payCounts.getOrDefault("REQUIRES_REVIEW", 0L),
                acctCounts.getOrDefault("PAST_DUE", 0L),
                acctCounts.getOrDefault("SUSPENDED", 0L),
                activeEndpoints,
                whCounts.getOrDefault("FAILED_PERMANENTLY", 0L),
                pendingWh,
                jdbcRepository.findRecentBillingRuns(organizationId, 5),
                jdbcRepository.findRecentPaymentFailures(organizationId, null, 5),
                jdbcRepository.findRecentThresholdAlerts(organizationId, null, 5),
                clockProvider.now()
        );
    }

    @Transactional(readOnly = true)
    public PagedResponse<CustomerDirectoryItemResponse> listCustomers(
            String orgHeader,
            String query,
            String paymentStanding,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAdminReporting(orgHeader);
        return listCustomers(tenant.organizationId(), query, paymentStanding, page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<CustomerDirectoryItemResponse> listCustomers(
            UUID organizationId,
            String query,
            String paymentStanding,
            int page,
            int size
    ) {
        int boundedPage = Math.max(0, page);
        int boundedSize = Math.max(1, Math.min(size, 100));
        long total = jdbcRepository.countCustomerIds(organizationId, query, paymentStanding);
        List<UUID> ids = total == 0 ? List.of()
                : jdbcRepository.findCustomerIdsPage(organizationId, query, paymentStanding, boundedPage, boundedSize);
        List<CustomerDirectoryItemResponse> content = jdbcRepository.loadCustomerDirectoryDetails(organizationId, ids);
        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / boundedSize);
        return new PagedResponse<>(
                content,
                new PagedResponse.PageMetadata(
                        boundedPage,
                        boundedSize,
                        total,
                        totalPages,
                        (long) (boundedPage + 1) * boundedSize < total,
                        boundedPage > 0
                )
        );
    }

    public Customer360Response getCustomer360(String orgHeader, UUID customerId) {
        var tenant = contextResolver.resolveAdminReporting(orgHeader);
        return getCustomer360(tenant.organizationId(), customerId);
    }

    @Override
    public Customer360Response getCustomer360(UUID organizationId, UUID customerId) {
        CustomerPaymentAccountResponse payAccount = safeGetPaymentAccount(organizationId, customerId);
        List<SubscriptionResponse> subs = subscriptionQueryApi.findCustomerSubscriptions(organizationId, customerId);
        List<InvoiceResponse> invoices = invoiceQueryApi.findCustomerInvoices(organizationId, customerId);
        List<AdminOverviewResponse.RecentPaymentFailureItem> payFailures =
                jdbcRepository.findRecentPaymentFailures(organizationId, customerId, 10);
        List<CreditAccountResponse> credits = creditQueryApi.findCustomerCreditAccounts(organizationId, customerId);
        List<BudgetResponse> budgets = liveSpendQueryApi.findCustomerActiveBudgets(organizationId, customerId);
        List<UsageSeriesPointResponse> usage = jdbcRepository.findUsageSeries(
                organizationId, customerId, null, null, 20);
        LiveSpendEstimateResponse liveSpend = safeGetLiveSpend(organizationId, customerId, subs);

        return new Customer360Response(
                organizationId,
                customerId,
                payAccount,
                subs,
                invoices,
                payFailures,
                credits,
                budgets,
                usage,
                liveSpend
        );
    }

    @Transactional(readOnly = true)
    public List<UsageSeriesPointResponse> getUsageSeries(
            String orgHeader,
            UUID customerId,
            String metricCode,
            WindowGranularity granularity,
            int limit
    ) {
        var tenant = contextResolver.resolveOrgRead(orgHeader);
        return getUsageSeries(tenant.organizationId(), customerId, metricCode, granularity, limit);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UsageSeriesPointResponse> getUsageSeries(
            UUID organizationId,
            UUID customerId,
            String metricCode,
            WindowGranularity granularity,
            int limit
    ) {
        int boundedLimit = Math.max(1, Math.min(limit, 200));
        return jdbcRepository.findUsageSeries(organizationId, customerId, metricCode, granularity, boundedLimit);
    }

    public CustomerPortalOverviewResponse getCustomerPortalOverview(String orgHeader, UUID requestedCustomerId) {
        var tenant = contextResolver.resolveOrgRead(orgHeader);
        UUID customerId = requestedCustomerId != null ? requestedCustomerId : findDefaultCustomerId(tenant.organizationId());
        return getCustomerPortalOverview(tenant.organizationId(), customerId);
    }

    @Override
    public CustomerPortalOverviewResponse getCustomerPortalOverview(UUID organizationId, UUID customerId) {
        List<SubscriptionResponse> subs = customerId != null
                ? subscriptionQueryApi.findCustomerSubscriptions(organizationId, customerId)
                : List.of();
        LiveSpendEstimateResponse liveSpend = customerId != null
                ? safeGetLiveSpend(organizationId, customerId, subs)
                : null;
        List<BudgetResponse> budgets = customerId != null
                ? liveSpendQueryApi.findCustomerActiveBudgets(organizationId, customerId)
                : List.of();
        List<AdminOverviewResponse.RecentThresholdAlertItem> alerts =
                jdbcRepository.findRecentThresholdAlerts(organizationId, customerId, 8);
        List<InvoiceResponse> invoices = customerId != null
                ? invoiceQueryApi.findCustomerInvoices(organizationId, customerId)
                : List.of();
        Map<CurrencyCode, BigDecimal> outstanding = customerId != null
                ? jdbcRepository.sumOutstandingPayablesByCurrency(organizationId, customerId)
                : Map.of();
        CustomerPaymentAccountResponse payAccount = customerId != null
                ? safeGetPaymentAccount(organizationId, customerId)
                : null;
        List<CreditAccountResponse> credits = customerId != null
                ? creditQueryApi.findCustomerCreditAccounts(organizationId, customerId)
                : List.of();
        List<UsageSeriesPointResponse> usage = jdbcRepository.findUsageSeries(
                organizationId, customerId, null, null, 12);
        long unreadNotifs = notificationQueryApi.countUnreadNotifications(organizationId, customerId);

        return new CustomerPortalOverviewResponse(
                organizationId,
                customerId,
                liveSpend,
                subs,
                budgets,
                alerts,
                invoices,
                outstanding,
                payAccount,
                credits,
                usage,
                unreadNotifs,
                clockProvider.now()
        );
    }

    public UUID findDefaultCustomerId(UUID organizationId) {
        List<UUID> ids = jdbcRepository.findCustomerIdsPage(organizationId, null, null, 0, 1);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private LiveSpendEstimateResponse safeGetLiveSpend(
            UUID organizationId,
            UUID customerId,
            List<SubscriptionResponse> subs
    ) {
        if (subs == null || subs.isEmpty()) {
            return null;
        }
        UUID preferredSubId = subs.stream()
                .filter(s -> s.status() == SubscriptionStatus.ACTIVE
                        || s.status() == SubscriptionStatus.TRIALING
                        || s.status() == SubscriptionStatus.PAST_DUE)
                .map(SubscriptionResponse::id)
                .findFirst()
                .orElse(null);
        if (preferredSubId == null) {
            return null;
        }
        try {
            return liveSpendQueryApi.getCurrentSpend(organizationId, customerId, preferredSubId);
        } catch (MeterFlowException | IllegalArgumentException ex) {
            return null;
        }
    }

    private CustomerPaymentAccountResponse safeGetPaymentAccount(UUID organizationId, UUID customerId) {
        try {
            return paymentQueryApi.getCustomerPaymentAccount(organizationId, customerId);
        } catch (MeterFlowException ex) {
            return null;
        }
    }
}
