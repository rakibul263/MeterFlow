package com.meterflow.reporting.api;

import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.api.PagedResponse;

import java.util.List;
import java.util.UUID;

public interface ReportingQueryApi {

    AdminOverviewResponse getAdminOverview(UUID organizationId);

    PagedResponse<CustomerDirectoryItemResponse> listCustomers(UUID organizationId, String query, String paymentStanding, int page, int size);

    Customer360Response getCustomer360(UUID organizationId, UUID customerId);

    List<UsageSeriesPointResponse> getUsageSeries(UUID organizationId, UUID customerId, String metricCode, WindowGranularity granularity, int limit);

    CustomerPortalOverviewResponse getCustomerPortalOverview(UUID organizationId, UUID customerId);
}
