package com.meterflow.customer.api;

import com.meterflow.identity.api.AuthTokenPair;
import com.meterflow.identity.api.UserSummary;

/**
 * Registration response returning the newly created user, initial organization, and token pair.
 */
public record AuthResponse(
        UserSummary user,
        OrganizationSummary organization,
        AuthTokenPair tokens
) {
}
