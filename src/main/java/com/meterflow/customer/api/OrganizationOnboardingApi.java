package com.meterflow.customer.api;

/**
 * Public onboarding facade exported by {@code customer} for self-service browser registration.
 */
public interface OrganizationOnboardingApi {

    AuthResponse register(RegisterRequest request, String clientIp);
}
