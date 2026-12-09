package com.meterflow.identity.api;

/**
 * Authentication response returned on login and refresh.
 * Note: clients storing tokens in browser storage should mitigate XSS; HttpOnly cookies are preferred for SPAs.
 */
public record LoginResponse(
        UserSummary user,
        AuthTokenPair tokens
) {
}
