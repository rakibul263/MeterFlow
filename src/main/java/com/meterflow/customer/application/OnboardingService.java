package com.meterflow.customer.application;

import com.meterflow.customer.api.AuthResponse;
import com.meterflow.customer.api.CreateOrganizationRequest;
import com.meterflow.customer.api.OrganizationOnboardingApi;
import com.meterflow.customer.api.OrganizationSummary;
import com.meterflow.customer.api.RegisterRequest;
import com.meterflow.identity.api.AuthTokenPair;
import com.meterflow.identity.api.RegisterUserCommand;
import com.meterflow.identity.api.UserIdentityApi;
import com.meterflow.identity.api.UserSummary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Coordinates atomic user registration + initial customer organization creation + initial OWNER binding.
 */
@Service
public class OnboardingService implements OrganizationOnboardingApi {

    private final UserIdentityApi userIdentityApi;
    private final OrganizationService organizationService;

    public OnboardingService(UserIdentityApi userIdentityApi, OrganizationService organizationService) {
        this.userIdentityApi = userIdentityApi;
        this.organizationService = organizationService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request, String clientIp) {
        userIdentityApi.checkRegistrationRateLimit(clientIp);

        UserSummary user = userIdentityApi.registerUser(new RegisterUserCommand(
                request.firstName(),
                request.lastName(),
                request.email(),
                request.password(),
                clientIp
        ));

        OrganizationSummary organization = organizationService.createOrganizationForUser(
                user.id(),
                user.email(),
                user.platformRole().name(),
                new CreateOrganizationRequest(
                        request.organizationName(),
                        null,
                        request.organizationSlug(),
                        user.email(),
                        null,
                        null,
                        "UTC"
                ),
                clientIp
        );

        AuthTokenPair tokens = userIdentityApi.issueTokensForUser(user.id());
        return new AuthResponse(user, organization, tokens);
    }
}
