package com.meterflow;

import com.meterflow.customer.api.OrganizationController;
import com.meterflow.customer.api.PlatformOrganizationController;
import com.meterflow.customer.api.RegistrationController;
import com.meterflow.customer.application.OnboardingService;
import com.meterflow.customer.application.OrganizationMembershipService;
import com.meterflow.customer.application.OrganizationService;
import com.meterflow.identity.api.AuthController;
import com.meterflow.identity.api.UserProfileController;
import com.meterflow.identity.application.AuthService;
import com.meterflow.identity.application.UserAccountService;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.config.MeterFlowObservabilityProperties;
import com.meterflow.shared.config.MeterFlowSecurityProperties;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WebMvc slice tests validating Phase 2 security gates, RFC 9457 DTO validation,
 * and strict separation between USER and PLATFORM_ADMIN roles.
 */
@WebMvcTest(controllers = {
        RegistrationController.class,
        AuthController.class,
        UserProfileController.class,
        OrganizationController.class,
        PlatformOrganizationController.class
})
@ActiveProfiles("test")
@Import({
        GlobalExceptionHandler.class,
        ProblemDetailFactory.class,
        CorrelationIdFilter.class,
        JwtAuthenticationFilter.class,
        SecurityConfig.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        CurrentActorAccessor.class
})
@EnableConfigurationProperties({
        MeterFlowObservabilityProperties.class,
        MeterFlowSecurityProperties.class
})
class AuthAndSecuritySliceTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OnboardingService onboardingService;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private UserAccountService userAccountService;

    @MockitoBean
    private OrganizationService organizationService;

    @MockitoBean
    private OrganizationMembershipService membershipService;

    @MockitoBean
    private AccessTokenAuthenticator tokenAuthenticator;

    @Test
    void invalidRegistrationPayloadReturnsRfc9457FieldViolations() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "firstName": "",
                                  "lastName": "Doe",
                                  "email": "not-an-email",
                                  "password": "short",
                                  "organizationName": "A"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    void protectedProfileAndOrganizationEndpointsRejectUnauthenticatedCalls() throws Exception {
        mockMvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(get("/api/v1/organizations"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(get("/api/v1/platform/organizations"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));
    }

    @Test
    void ordinaryCustomerUserCannotAccessPlatformAdminEndpoints() throws Exception {
        AuthenticatedActor userActor = new AuthenticatedActor(
                UUID.randomUUID(),
                "owner@acme.io",
                PlatformRole.USER
        );
        when(tokenAuthenticator.authenticateBearerToken("user-token"))
                .thenReturn(Optional.of(userActor));

        mockMvc.perform(get("/api/v1/platform/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer user-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));
    }

    @Test
    void platformAdminCanAccessPlatformGovernanceEndpoint() throws Exception {
        AuthenticatedActor adminActor = new AuthenticatedActor(
                UUID.randomUUID(),
                "ops@meterflow.dev",
                PlatformRole.PLATFORM_ADMIN
        );
        when(tokenAuthenticator.authenticateBearerToken("admin-token"))
                .thenReturn(Optional.of(adminActor));
        when(organizationService.listAllOrganizationsForPlatformAdmin(0, 20))
                .thenReturn(new PagedResponse<>(List.of(), new PagedResponse.PageMetadata(0, 20, 0, 0, false, false)));

        mockMvc.perform(get("/api/v1/platform/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());
    }
}
