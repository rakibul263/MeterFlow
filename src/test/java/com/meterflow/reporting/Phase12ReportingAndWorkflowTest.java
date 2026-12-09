package com.meterflow.reporting;

import com.meterflow.credits.api.CreditQueryApi;
import com.meterflow.customer.api.OrganizationAccessApi;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.customer.api.OrganizationSummary;
import com.meterflow.invoicing.api.InvoiceQueryApi;
import com.meterflow.livespend.api.LiveSpendQueryApi;
import com.meterflow.notification.api.NotificationQueryApi;
import com.meterflow.payments.api.PaymentQueryApi;
import com.meterflow.reporting.api.AdminOverviewResponse;
import com.meterflow.reporting.api.Customer360Response;
import com.meterflow.reporting.api.CustomerDirectoryItemResponse;
import com.meterflow.reporting.api.CustomerPortalOverviewResponse;
import com.meterflow.reporting.application.ReportingContextResolver;
import com.meterflow.reporting.application.ReportingQueryService;
import com.meterflow.reporting.application.UiSessionContextService;
import com.meterflow.reporting.domain.ReportingErrorCode;
import com.meterflow.reporting.domain.ReportingException;
import com.meterflow.reporting.infrastructure.ReportingJdbcRepository;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.subscription.api.SubscriptionQueryApi;
import com.meterflow.subscription.api.SubscriptionResponse;
import com.meterflow.subscription.api.SubscriptionStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class Phase12ReportingAndWorkflowTest {

    @Mock private ReportingContextResolver contextResolver;
    @Mock private ReportingJdbcRepository jdbcRepository;
    @Mock private SubscriptionQueryApi subscriptionQueryApi;
    @Mock private InvoiceQueryApi invoiceQueryApi;
    @Mock private PaymentQueryApi paymentQueryApi;
    @Mock private CreditQueryApi creditQueryApi;
    @Mock private LiveSpendQueryApi liveSpendQueryApi;
    @Mock private NotificationQueryApi notificationQueryApi;
    @Mock private CurrentActorAccessor currentActorAccessor;
    @Mock private OrganizationAccessApi organizationAccessApi;

    private final Instant now = Instant.parse("2026-12-09T10:00:00Z");
    private final ClockProvider clockProvider = () -> now;

    private ReportingQueryService reportingQueryService;
    private UiSessionContextService uiSessionContextService;

    private UUID orgId;
    private UUID customerId;
    private UUID userId;

    @BeforeEach
    void setUp() {
        orgId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        userId = UUID.randomUUID();

        reportingQueryService = new ReportingQueryService(
                contextResolver,
                jdbcRepository,
                subscriptionQueryApi,
                invoiceQueryApi,
                paymentQueryApi,
                creditQueryApi,
                liveSpendQueryApi,
                notificationQueryApi,
                clockProvider
        );
        uiSessionContextService = new UiSessionContextService(
                currentActorAccessor,
                organizationAccessApi,
                notificationQueryApi,
                jdbcRepository
        );
    }

    @Test
    void adminOverviewPreservesSeparatedCurrencyMapsAndSumsPendingWebhooks() {
        when(jdbcRepository.countDistinctCustomers(orgId)).thenReturn(12L);
        when(jdbcRepository.countSubscriptionsByStatus(orgId)).thenReturn(Map.of("ACTIVE", 9L, "TRIALING", 3L));
        when(jdbcRepository.countInvoicesByStatus(orgId)).thenReturn(Map.of("FINALIZED", 18L, "DRAFT", 2L));
        when(jdbcRepository.sumFinalizedInvoicesByCurrency(orgId)).thenReturn(Map.of(
                CurrencyCode.BDT, new BigDecimal("145000.50"),
                CurrencyCode.USD, new BigDecimal("820.25")
        ));
        when(jdbcRepository.sumOutstandingPayablesByCurrency(orgId, null)).thenReturn(Map.of(
                CurrencyCode.BDT, new BigDecimal("12000.00")
        ));
        when(jdbcRepository.sumAvailableCreditsByCurrency(orgId)).thenReturn(Map.of(
                CurrencyCode.USD, new BigDecimal("45.00")
        ));
        when(jdbcRepository.countPaymentsByStatus(orgId)).thenReturn(Map.of("SUCCEEDED", 15L, "FAILED", 2L, "REQUIRES_REVIEW", 1L));
        when(jdbcRepository.countAccountsByPaymentStatus(orgId)).thenReturn(Map.of("PAST_DUE", 1L, "SUSPENDED", 1L));
        when(jdbcRepository.countActiveWebhookEndpoints(orgId)).thenReturn(3L);
        when(jdbcRepository.countWebhookDeliveriesByStatus(orgId)).thenReturn(Map.of(
                "PENDING", 2L,
                "RETRY_SCHEDULED", 3L,
                "PROCESSING", 1L,
                "FAILED_PERMANENTLY", 4L
        ));
        when(jdbcRepository.findRecentBillingRuns(orgId, 5)).thenReturn(List.of());
        when(jdbcRepository.findRecentPaymentFailures(orgId, null, 5)).thenReturn(List.of());
        when(jdbcRepository.findRecentThresholdAlerts(orgId, null, 5)).thenReturn(List.of());

        AdminOverviewResponse response = reportingQueryService.getAdminOverview(orgId);

        assertThat(response.totalCustomers()).isEqualTo(12L);
        assertThat(response.finalizedInvoicedAmountByCurrency()).containsEntry(CurrencyCode.BDT, new BigDecimal("145000.50"));
        assertThat(response.finalizedInvoicedAmountByCurrency()).containsEntry(CurrencyCode.USD, new BigDecimal("820.25"));
        assertThat(response.pendingWebhookDeliveriesCount()).isEqualTo(6L);
        assertThat(response.failedWebhookDeliveriesCount()).isEqualTo(4L);
        assertThat(response.generatedAt()).isEqualTo(now);
    }

    @Test
    void customerDirectoryHandlesPaginationAndEmptyResultSafely() {
        when(jdbcRepository.countCustomerIds(orgId, null, null)).thenReturn(0L);
        PagedResponse<CustomerDirectoryItemResponse> empty = reportingQueryService.listCustomers(orgId, null, null, 0, 20);
        assertThat(empty.content()).isEmpty();
        assertThat(empty.page().totalPages()).isZero();
        assertThat(empty.page().hasNext()).isFalse();

        when(jdbcRepository.countCustomerIds(orgId, null, "PAST_DUE")).thenReturn(25L);
        when(jdbcRepository.findCustomerIdsPage(orgId, null, "PAST_DUE", 0, 20)).thenReturn(List.of(customerId));
        CustomerDirectoryItemResponse item = new CustomerDirectoryItemResponse(
                customerId, 1, 1, 2, "PAST_DUE",
                Map.of(CurrencyCode.USD, new BigDecimal("50.00")),
                Map.of(),
                now
        );
        when(jdbcRepository.loadCustomerDirectoryDetails(orgId, List.of(customerId))).thenReturn(List.of(item));

        PagedResponse<CustomerDirectoryItemResponse> paged = reportingQueryService.listCustomers(orgId, null, "PAST_DUE", 0, 20);
        assertThat(paged.content()).containsExactly(item);
        assertThat(paged.page().totalPages()).isEqualTo(2);
        assertThat(paged.page().hasNext()).isTrue();
        assertThat(paged.page().hasPrevious()).isFalse();
    }

    @Test
    void customer360AndPortalOverviewDegradeGracefullyWithoutOptionalDependencies() {
        UUID subId = UUID.randomUUID();
        SubscriptionResponse activeSub = new SubscriptionResponse(
                subId, orgId, customerId, UUID.randomUUID(), UUID.randomUUID(),
                CurrencyCode.USD, com.meterflow.catalogue.api.BillingCycle.MONTHLY,
                SubscriptionStatus.ACTIVE, 2, true, 1,
                now, now, now.plusSeconds(86400), now.plusSeconds(86400),
                null, null, false, false, false, null, null, null, null, null, 1L, now, now
        );
        when(subscriptionQueryApi.findCustomerSubscriptions(orgId, customerId)).thenReturn(List.of(activeSub));
        when(paymentQueryApi.getCustomerPaymentAccount(orgId, customerId))
                .thenThrow(new ReportingException(ReportingErrorCode.ORGANIZATION_CONTEXT_REQUIRED, "Not initialized"));
        when(liveSpendQueryApi.getCurrentSpend(orgId, customerId, subId))
                .thenThrow(new ReportingException(ReportingErrorCode.ORGANIZATION_CONTEXT_REQUIRED, "No usage yet"));
        when(invoiceQueryApi.findCustomerInvoices(orgId, customerId)).thenReturn(List.of());
        when(creditQueryApi.findCustomerCreditAccounts(orgId, customerId)).thenReturn(List.of());
        when(liveSpendQueryApi.findCustomerActiveBudgets(orgId, customerId)).thenReturn(List.of());
        when(jdbcRepository.findRecentPaymentFailures(orgId, customerId, 10)).thenReturn(List.of());
        when(jdbcRepository.findUsageSeries(orgId, customerId, null, null, 20)).thenReturn(List.of());
        when(jdbcRepository.findUsageSeries(orgId, customerId, null, null, 12)).thenReturn(List.of());
        when(jdbcRepository.findRecentThresholdAlerts(orgId, customerId, 8)).thenReturn(List.of());
        when(jdbcRepository.sumOutstandingPayablesByCurrency(orgId, customerId)).thenReturn(Map.of());
        when(notificationQueryApi.countUnreadNotifications(orgId, customerId)).thenReturn(2L);

        Customer360Response c360 = reportingQueryService.getCustomer360(orgId, customerId);
        assertThat(c360.paymentAccount()).isNull();
        assertThat(c360.liveSpendEstimate()).isNull();
        assertThat(c360.subscriptions()).hasSize(1);

        CustomerPortalOverviewResponse portal = reportingQueryService.getCustomerPortalOverview(orgId, customerId);
        assertThat(portal.customerId()).isEqualTo(customerId);
        assertThat(portal.unreadNotificationsCount()).isEqualTo(2L);
        assertThat(portal.liveSpendEstimate()).isNull();
    }

    @Test
    void workspaceContextEnforcesRoleCapabilitiesAndSupportsPlatformAdminWithZeroMemberships() {
        MockHttpSession session = new MockHttpSession();
        OrganizationSummary org = new OrganizationSummary(
                orgId, "Acme AI", "Acme AI Ltd.", "acme-ai", "ACTIVE",
                "billing@acme.io", null, "US", "UTC", OrganizationRole.VIEWER, now
        );

        when(currentActorAccessor.getRequiredActor()).thenReturn(new AuthenticatedActor(userId, "u@acme.io", PlatformRole.USER));
        when(organizationAccessApi.findActiveOrganizationIds(userId)).thenReturn(List.of(orgId));
        when(organizationAccessApi.findOrganization(orgId)).thenReturn(Optional.of(org));
        when(organizationAccessApi.requireActiveOrganization(orgId)).thenReturn(org);
        when(organizationAccessApi.requirePermission(orgId, OrganizationPermission.ORG_READ)).thenReturn(OrganizationRole.VIEWER);
        when(jdbcRepository.findCustomerIdsPage(orgId, null, null, 0, 1)).thenReturn(List.of(customerId));
        when(notificationQueryApi.countUnreadNotifications(orgId, customerId)).thenReturn(1L);

        // VIEWER rejected from Admin Console, permitted Customer Portal
        assertThatThrownBy(() -> uiSessionContextService.requireAdminWorkspace(session, null, null))
                .isInstanceOf(AccessDeniedException.class);
        var viewerPortal = uiSessionContextService.requireCustomerWorkspace(session, null, null);
        assertThat(viewerPortal.canAccessAdmin()).isFalse();
        assertThat(viewerPortal.canBillingManage()).isFalse();

        // DEVELOPER granted Admin integration manage without billing manage
        when(organizationAccessApi.requirePermission(orgId, OrganizationPermission.ORG_READ)).thenReturn(OrganizationRole.DEVELOPER);
        var devAdmin = uiSessionContextService.requireAdminWorkspace(session, null, null);
        assertThat(devAdmin.canAccessAdmin()).isTrue();
        assertThat(devAdmin.canIntegrationManage()).isTrue();
        assertThat(devAdmin.canBillingManage()).isFalse();

        // PLATFORM_ADMIN with zero organization memberships retains admin access
        UUID platId = UUID.randomUUID();
        when(currentActorAccessor.getRequiredActor()).thenReturn(new AuthenticatedActor(platId, "ops@meterflow.io", PlatformRole.PLATFORM_ADMIN));
        when(organizationAccessApi.findActiveOrganizationIds(platId)).thenReturn(List.of());
        var platCtx = uiSessionContextService.requireAdminWorkspace(new MockHttpSession(), null, null);
        assertThat(platCtx.isPlatformAdmin()).isTrue();
        assertThat(platCtx.canAccessAdmin()).isTrue();
        assertThat(platCtx.activeOrganizationId()).isNull();
    }
}
