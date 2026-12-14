package com.meterflow.reporting;

import com.meterflow.customer.api.AuthResponse;
import com.meterflow.customer.api.OrganizationAccessApi;
import com.meterflow.customer.api.OrganizationOnboardingApi;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.customer.api.OrganizationSummary;
import com.meterflow.identity.api.AuthTokenPair;
import com.meterflow.identity.api.LoginRequest;
import com.meterflow.identity.api.LoginResponse;
import com.meterflow.identity.api.UiAuthenticationApi;
import com.meterflow.identity.api.UserSummary;
import com.meterflow.notification.api.NotificationQueryApi;
import com.meterflow.reporting.api.AdminOverviewResponse;
import com.meterflow.reporting.api.AdminPortalController;
import com.meterflow.reporting.api.CustomerPortalController;
import com.meterflow.reporting.api.ReportingController;
import com.meterflow.reporting.api.UiAuthController;
import com.meterflow.reporting.api.UiMvcExceptionHandler;
import com.meterflow.reporting.application.ReportingContextResolver;
import com.meterflow.reporting.application.ReportingQueryService;
import com.meterflow.reporting.application.UiSessionContextService;
import com.meterflow.reporting.infrastructure.ReportingJdbcRepository;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.config.MeterFlowObservabilityProperties;
import com.meterflow.shared.config.MeterFlowSecurityProperties;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.exception.GlobalExceptionHandler;
import com.meterflow.shared.exception.ProblemDetailFactory;
import com.meterflow.shared.logging.CorrelationIdFilter;
import com.meterflow.shared.security.AccessTokenAuthenticator;
import com.meterflow.shared.security.JwtAuthenticationFilter;
import com.meterflow.shared.security.RestAccessDeniedHandler;
import com.meterflow.shared.security.RestAuthenticationEntryPoint;
import com.meterflow.shared.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
        UiAuthController.class,
        AdminPortalController.class,
        CustomerPortalController.class,
        ReportingController.class
})
@ActiveProfiles("test")
@Import({
        UiMvcExceptionHandler.class,
        GlobalExceptionHandler.class,
        ProblemDetailFactory.class,
        CorrelationIdFilter.class,
        JwtAuthenticationFilter.class,
        SecurityConfig.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        CurrentActorAccessor.class,
        UiSessionContextService.class,
        ReportingContextResolver.class
})
@EnableConfigurationProperties({
        MeterFlowObservabilityProperties.class,
        MeterFlowSecurityProperties.class
})
class Phase12UiSecurityAndControllerTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private UiAuthenticationApi uiAuthenticationApi;
    @MockitoBean private OrganizationOnboardingApi onboardingApi;
    @MockitoBean private OrganizationAccessApi organizationAccessApi;
    @MockitoBean private NotificationQueryApi notificationQueryApi;
    @MockitoBean private ReportingJdbcRepository reportingJdbcRepository;
    @MockitoBean private ReportingQueryService reportingQueryService;
    @MockitoBean private AccessTokenAuthenticator tokenAuthenticator;

    private final UUID orgId = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private final UUID userId = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private final UUID customerId = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private final UUID entityId = UUID.fromString("44444444-4444-4444-4444-444444444444");

    @Test
    void unauthenticatedRequestsRespectHtmlVsApiContract() throws Exception {
        mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Sign in to your account")))
                .andExpect(content().string(containsString("_csrf")));

        mockMvc.perform(get("/register"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Create organization account")));

        mockMvc.perform(get("/unauthorized"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(containsString("Authentication required")));

        mockMvc.perform(get("/session-expired"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(containsString("Your session has expired")));

        mockMvc.perform(get("/admin"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));

        mockMvc.perform(get("/portal"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));

        mockMvc.perform(get("/api/v1/reporting/admin-overview"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));
    }

    @Test
    void sessionLoginDoesNotLeakTokensToHtmlAndRedirectsByRoleWithCsrfProtectedLogout() throws Exception {
        UserSummary viewerUser = new UserSummary(userId, "viewer@acme.io", "View", "User", "Viewer User", PlatformRole.USER, true, Instant.now());
        LoginResponse loginResp = new LoginResponse(viewerUser, new AuthTokenPair("raw-jwt-secret-should-never-render", "raw-refresh-secret", "Bearer", 900));
        when(uiAuthenticationApi.login(eq(new LoginRequest("viewer@acme.io", "ValidPassword123!")), any())).thenReturn(loginResp);
        when(organizationAccessApi.findActiveOrganizationIds(userId)).thenReturn(List.of(orgId));
        OrganizationSummary orgSummary = orgSummary(OrganizationRole.VIEWER);
        when(organizationAccessApi.findOrganization(orgId)).thenReturn(Optional.of(orgSummary));
        when(organizationAccessApi.requirePermission(orgId, OrganizationPermission.ORG_READ)).thenReturn(OrganizationRole.VIEWER);
        when(organizationAccessApi.requireActiveOrganization(orgId)).thenReturn(orgSummary);
        when(reportingJdbcRepository.findCustomerIdsPage(orgId, null, null, 0, 1)).thenReturn(List.of(customerId));
        when(notificationQueryApi.countUnreadNotifications(orgId, customerId)).thenReturn(3L);

        // Login with missing CSRF token is denied with 403 (/forbidden), and invalid requested session redirects to /session-expired
        mockMvc.perform(post("/login")
                        .param("email", "viewer@acme.io")
                        .param("password", "ValidPassword123!"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/forbidden"));

        mockMvc.perform(get("/admin")
                        .with(req -> {
                            req.setRequestedSessionId("expired-session-id");
                            req.setRequestedSessionIdValid(false);
                            return req;
                        }))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/session-expired"));

        MvcResult loginResult = mockMvc.perform(post("/login")
                        .with(csrf())
                        .param("email", "viewer@acme.io")
                        .param("password", "ValidPassword123!"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/portal"))
                .andReturn();

        MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);

        // VIEWER cannot access Admin HTML views -> redirected to /forbidden
        mockMvc.perform(get("/admin").session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/forbidden"));

        mockMvc.perform(get("/forbidden").session(session))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("Go to Customer Portal")));

        // VIEWER can access Portal overview and zero secrets appear in rendered HTML
        mockMvc.perform(get("/portal").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("NON-FINAL ESTIMATE")))
                .andExpect(content().string(not(containsString("raw-jwt-secret-should-never-render"))))
                .andExpect(content().string(not(containsString("raw-refresh-secret"))));

        // VIEWER does not see mock provider admin scenario overrides on portal payments
        mockMvc.perform(get("/portal/payments").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Sandbox Mock Provider")))
                .andExpect(content().string(not(containsString("platform/payments/mock-scenarios"))));

        // Logout with CSRF invalidates refresh token and clears session cookie
        mockMvc.perform(post("/logout").with(csrf()).session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?loggedOut=true"))
                .andExpect(cookie().maxAge("METERFLOW_SESSION", 0));

        verify(uiAuthenticationApi).logout(eq("raw-refresh-secret"), any());
    }

    @Test
    void rendersAll20AdminViewsAndAll12PortalViewsCleanlyAndSeparatesPlatformAdminControls() throws Exception {
        UserSummary ownerUser = new UserSummary(userId, "owner@acme.io", "Owner", "User", "Owner User", PlatformRole.USER, true, Instant.now());
        when(uiAuthenticationApi.login(any(), any())).thenReturn(new LoginResponse(ownerUser, new AuthTokenPair("atk", "rtk", "Bearer", 900)));
        when(organizationAccessApi.findActiveOrganizationIds(userId)).thenReturn(List.of(orgId));
        OrganizationSummary orgSummary = orgSummary(OrganizationRole.OWNER);
        when(organizationAccessApi.findOrganization(orgId)).thenReturn(Optional.of(orgSummary));
        when(organizationAccessApi.requirePermission(orgId, OrganizationPermission.ORG_READ)).thenReturn(OrganizationRole.OWNER);
        when(organizationAccessApi.requireActiveOrganization(orgId)).thenReturn(orgSummary);
        when(reportingJdbcRepository.findCustomerIdsPage(orgId, null, null, 0, 1)).thenReturn(List.of(customerId));

        MvcResult res = mockMvc.perform(post("/login")
                        .with(csrf())
                        .param("email", "owner@acme.io")
                        .param("password", "ValidPassword123!"))
                .andExpect(redirectedUrl("/admin"))
                .andReturn();
        MockHttpSession ownerSession = (MockHttpSession) res.getRequest().getSession(false);

        List<String> adminPaths = List.of(
                "/admin", "/admin/customers", "/admin/customers/" + customerId, "/admin/metrics",
                "/admin/usage-events", "/admin/aggregations", "/admin/pricing-plans",
                "/admin/pricing-plans/" + entityId, "/admin/subscriptions",
                "/admin/subscriptions/" + entityId, "/admin/billing-runs", "/admin/invoices",
                "/admin/invoices/" + entityId, "/admin/credits", "/admin/payments",
                "/admin/dunning", "/admin/webhooks", "/admin/simulator",
                "/admin/reports", "/admin/settings"
        );
        for (String path : adminPaths) {
            mockMvc.perform(get(path).session(ownerSession))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Skip to main content")));
        }

        // Ordinary org OWNER sees simulation safety warning, NOT platform admin mock controls
        mockMvc.perform(get("/admin/simulator").session(ownerSession))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Read-Only Simulation Warning")));

        mockMvc.perform(get("/admin/payments").session(ownerSession))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Platform Admin: Mock Payment Provider Scenarios"))));

        List<String> portalPaths = List.of(
                "/portal", "/portal/usage", "/portal/spend", "/portal/budgets",
                "/portal/subscriptions", "/portal/invoices", "/portal/invoices/" + entityId,
                "/portal/payments", "/portal/credits", "/portal/webhooks",
                "/portal/notifications", "/portal/settings"
        );
        for (String path : portalPaths) {
            mockMvc.perform(get(path).session(ownerSession))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Skip to main content")));
        }

        mockMvc.perform(get("/portal/spend").session(ownerSession))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Estimated Usage Charges Only")));
    }

    @Test
    void reportingRestEndpointRequiresAdminRoleForAdminOverviewButPermitsStatelessBearer() throws Exception {
        UUID viewerId = UUID.randomUUID();
        when(tokenAuthenticator.authenticateBearerToken("viewer-jwt"))
                .thenReturn(Optional.of(new AuthenticatedActor(viewerId, "v@acme.io", PlatformRole.USER)));
        when(reportingQueryService.getAdminOverview("null"))
                .thenThrow(new AccessDeniedException("Denied"));
        when(reportingQueryService.getAdminOverview(orgId.toString()))
                .thenThrow(new AccessDeniedException("VIEWER cannot view admin overview"));

        mockMvc.perform(get("/api/v1/reporting/admin-overview")
                        .header("Authorization", "Bearer viewer-jwt")
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));

        when(tokenAuthenticator.authenticateBearerToken("admin-jwt"))
                .thenReturn(Optional.of(new AuthenticatedActor(userId, "a@acme.io", PlatformRole.USER)));
        org.mockito.Mockito.doReturn(new AdminOverviewResponse(
                        orgId, 4, 3, 1, 0, 0, 0, 1, 5,
                        Map.of(CurrencyCode.BDT, new BigDecimal("2500.00")),
                        Map.of(CurrencyCode.USD, new BigDecimal("100.00")),
                        Map.of(CurrencyCode.USD, new BigDecimal("25.00")),
                        5, 1, 0, 1, 0, 2, 0, 0,
                        List.of(), List.of(), List.of(), Instant.now()
                ))
                .when(reportingQueryService).getAdminOverview(orgId.toString());

        mockMvc.perform(get("/api/v1/reporting/admin-overview")
                        .header("Authorization", "Bearer admin-jwt")
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCustomers").value(4))
                .andExpect(jsonPath("$.finalizedInvoicedAmountByCurrency.BDT").value(2500.00));
    }

    @Test
    void registrationCreatesAuthenticatedSessionRedirectingToAdmin() throws Exception {
        UserSummary owner = new UserSummary(userId, "new@acme.io", "New", "Owner", "New Owner", PlatformRole.USER, true, Instant.now());
        OrganizationSummary orgSummary = orgSummary(OrganizationRole.OWNER);
        when(onboardingApi.register(any(), any())).thenReturn(
                new AuthResponse(owner, orgSummary, new AuthTokenPair("atk", "rtk", "Bearer", 900)));

        mockMvc.perform(post("/register")
                        .with(csrf())
                        .param("firstName", "New")
                        .param("lastName", "Owner")
                        .param("email", "new@acme.io")
                        .param("password", "StrongPass1234!")
                        .param("organizationName", "Acme Corp"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"));
    }

    private OrganizationSummary orgSummary(OrganizationRole role) {
        return new OrganizationSummary(
                orgId, "Acme AI", "Acme AI Ltd.", "acme-ai", "ACTIVE",
                "billing@acme.io", null, "US", "UTC", role, Instant.now()
        );
    }
}
