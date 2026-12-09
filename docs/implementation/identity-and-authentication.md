# Identity & Authentication Architecture (Phase 2)

## 1. Domain Model & Normalization

All platform user accounts live in `com.meterflow.identity.domain.UserAccount` backed by table `users` in [V2__init_identity_and_customer.sql](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/db/migration/V2__init_identity_and_customer.sql).

- **Email Normalization**: `EmailNormalizer.normalize(rawEmail)` trims whitespace and lowercases using `Locale.ROOT` prior to persistence, uniqueness checks, login lookups, and password validation. Both unique index `uq_users_email` and application checks enforce case-insensitive uniqueness.
- **Account Status**: `UserStatus` supports `ACTIVE`, `SUSPENDED`, and `DISABLED`. Only `ACTIVE` accounts can log in, rotate refresh tokens, or authenticate Bearer JWTs.
- **Profile Updates (`PATCH /api/v1/users/me`)**: Only permitted attributes (`firstName`, `lastName`, `displayName`) are editable via `UpdateProfileRequest`. Partial updates leave `displayName` unchanged when omitted instead of overwriting it. Email, `platformRole`, and `status` cannot be mutated through profile endpoints.

---

## 2. Password Hashing & Security Policy

- **BCrypt Encoder**: Configured in `IdentitySecurityConfig` using `BCryptPasswordEncoder(authProperties.bcryptStrength())`. `MeterFlowAuthProperties` enforces `@Min(10)` and `@Max(14)` (`12` in local/prod profiles, `10` in test profile).
- **Password Policy (`PasswordPolicyValidator`)**:
  - Length must be between `12` (`MIN_LENGTH`) and `128` (`MAX_LENGTH`) characters.
  - Must contain at least `4` distinct characters.
  - Rejects common guessable passwords (`COMMON_WEAK_PASSWORDS`) case-insensitively.
  - Rejects passwords containing the email local part (when length ≥ 4).
- **Non-Disclosure**: Password hashes (`password_hash`) are omitted from `UserSummary` and `UserProfileResponse` and never emitted in logs, error payloads, or `audit_logs` metadata.
- **Timing Side-Channel Mitigation**: During `AuthService.login`, if no user matches the normalized email, `AuthService` still runs `passwordEncoder.matches(request.password(), dummyPasswordHash)` using a BCrypt hash encoded with the active work factor before returning generic `INVALID_CREDENTIALS`.

---

## 3. JWT Access Token Design & Validation

`JwtTokenService` (implementing `shared.security.AccessTokenAuthenticator`) issues and verifies compact JWS tokens signed with HS256 (`NimbusJwtEncoder` / `NimbusJwtDecoder`).

### Claims Issued
- `jti`: Time-ordered UUIDv7 identifier (`UuidV7Generator.next()`).
- `iss`: Configured issuer (`meterflow.security.jwt.issuer`, default `https://meterflow.dev`).
- `aud`: Configured audience (`meterflow.security.jwt.audience`, default `meterflow-api`).
- `sub`: User UUID (`UserAccount.id`).
- `iat` & `nbf`: Issued-at timestamp from `ClockProvider.now()`.
- `exp`: `now + meterflow.security.jwt.access-token-ttl` (`PT15M`).
- `email`: Normalized user email.
- `platform_role`: Authoritative `PlatformRole` name (`USER` or `PLATFORM_ADMIN`).

### Validation Pipeline (`authenticateBearerToken`)
Every Bearer request passes through `JwtAuthenticationFilter` -> `JwtTokenService.authenticateBearerToken`:
1. Verifies HS256 HMAC signature against `SecretKeySpec(secretBytes, "HmacSHA256")`, rejecting unsigned (`alg=none`) or tampered tokens.
2. Enforces `JwtIssuerValidator` (`iss`), custom `audienceValidator` (`aud`), and custom `clockValidator` (`exp` strictly after `clockProvider.now()`, `nbf` not after `now`).
3. Loads `UserAccount` by `sub` UUID from `UserAccountJpaRepository` and requires `UserAccount::isActive`, populating `AuthenticatedActor(userId, email, platformRole)` into Spring Security's `SecurityContextHolder`.

---

## 4. Refresh Token Rotation, Reuse Detection, and Revocation

Opaque refresh tokens follow a `mf_rt_<base64url>` format generated from 32 cryptographically random bytes (`SecureRandom`) in `TokenHasher`. Only the 64-character SHA-256 hex digest is stored in `refresh_tokens.token_hash`.

```mermaid
sequenceDiagram
    participant C as Client
    participant A as AuthService
    participant R as RefreshTokenRepo (PG)
    participant F as TokenFamilyRevocationService (REQUIRES_NEW)

    C->>A: POST /api/v1/auth/refresh (rawRefreshToken)
    A->>R: findForUpdateByTokenHash(sha256) [PESSIMISTIC_WRITE]
    alt Token already revoked (reuse detected)
        A->>F: revokeFamilyOnReuse(userId, familyId, ip)
        F->>R: UPDATE refresh_tokens SET revoked_at=now WHERE family_id=? AND revoked_at IS NULL
        F->>F: Write REFRESH_TOKEN_REUSE_REVOKED audit log (commits)
        A-->>C: 401 TOKEN_REUSE_DETECTED
    else Token active and unexpired
        A->>R: Mark old token replacedByTokenId & revokedAt=now
        A->>R: Save replacement RefreshToken (same familyId)
        A-->>C: 200 LoginResponse (new accessToken + new refreshToken)
    end
```

### Lifecycle Rules
- **Rotation (`POST /api/v1/auth/refresh`)**: Uses `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) to serialize concurrent refresh requests on the same token hash. Marks the consumed token with `revokedAt` (`reason = "ROTATED"`) and `replacedByTokenId`, then persists a replacement token sharing the same `familyId`.
- **Reuse Detection**: If a previously revoked token is presented again, `TokenFamilyRevocationService.revokeFamilyOnReuse` executes inside `Propagation.REQUIRES_NEW` so bulk revocation (`REUSE_DETECTED`) and the `REFRESH_TOKEN_REUSE_REVOKED` audit event commit permanently while the outer HTTP transaction returns `401 Unauthorized` (`TOKEN_REUSE_DETECTED`).
- **Logout (`POST /api/v1/auth/logout`)**: Idempotently revokes the presented refresh token (`reason = "LOGOUT"`) and records `USER_LOGOUT` in `audit_logs`.
- **Password Rotation (`PATCH /api/v1/users/me/password`)**: Verifies `currentPassword`, validates `newPassword` against `PasswordPolicyValidator`, updates the BCrypt hash, revokes **all active refresh tokens** across all families for that user (`PASSWORD_CHANGED`), and records `PASSWORD_CHANGED`.

---

## 5. Authentication Rate Limiting

`AuthRateLimiter` protects `register`, `login`, and `refresh` endpoints using an atomic Redis Lua script (`INCR` + conditional `PEXPIRE` on count `1`).

- Redis Key Pattern: `meterflow:ratelimit:auth:<endpointKey>:<clientIp>`
- Default Configuration: Enabled (`20/min` in `prod`, `30/min` in `local`, `false` in `test`).
- Response on Exceedance: Throws `RateLimitExceededException`, translated by `GlobalExceptionHandler` to HTTP `429 Too Many Requests` (RFC 9457 Problem Details with `errorCode = RATE_LIMIT_EXCEEDED`) and an explicit `Retry-After` response header.
- Fail-Safe Behavior: If `StringRedisTemplate` is absent or throws a transient Redis error, the limiter logs a warning and degrades gracefully without taking down authentication traffic.
