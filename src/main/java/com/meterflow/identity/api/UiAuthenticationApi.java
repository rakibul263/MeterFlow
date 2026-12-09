package com.meterflow.identity.api;

/**
 * Public authentication facade exported by {@code identity} for Phase 12 server-side
 * session login and logout revocation without storing JWTs in browser storage.
 */
public interface UiAuthenticationApi {

    LoginResponse login(LoginRequest request, String clientIp);

    void logout(String rawRefreshToken, String clientIp);
}
