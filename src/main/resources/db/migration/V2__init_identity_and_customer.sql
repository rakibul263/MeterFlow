-- Phase 2 Migration: Identity, Refresh Tokens, Customer Organizations, Memberships, and Audit Logs

CREATE TABLE IF NOT EXISTS users (
    id              UUID            NOT NULL,
    email           VARCHAR(255)    NOT NULL,
    password_hash   VARCHAR(255)    NOT NULL,
    first_name      VARCHAR(100)    NOT NULL,
    last_name       VARCHAR(100)    NOT NULL,
    display_name    VARCHAR(200)    NOT NULL,
    platform_role   VARCHAR(30)     NOT NULL DEFAULT 'USER',
    status          VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE',
    email_verified  BOOLEAN         NOT NULL DEFAULT FALSE,
    last_login_at   TIMESTAMPTZ,
    version         BIGINT          NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ     NOT NULL,
    updated_at      TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_users PRIMARY KEY (id),
    CONSTRAINT uq_users_email UNIQUE (email),
    CONSTRAINT chk_users_platform_role CHECK (platform_role IN ('USER', 'PLATFORM_ADMIN')),
    CONSTRAINT chk_users_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'DISABLED'))
);

CREATE INDEX IF NOT EXISTS idx_users_status ON users (status);

CREATE TABLE IF NOT EXISTS refresh_tokens (
    id                      UUID            NOT NULL,
    user_id                 UUID            NOT NULL,
    family_id               UUID            NOT NULL,
    token_hash              VARCHAR(64)     NOT NULL,
    expires_at              TIMESTAMPTZ     NOT NULL,
    revoked_at              TIMESTAMPTZ,
    revoked_reason          VARCHAR(50),
    replaced_by_token_id    UUID,
    version                 BIGINT          NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_refresh_tokens PRIMARY KEY (id),
    CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uq_refresh_tokens_hash UNIQUE (token_hash)
);

CREATE INDEX IF NOT EXISTS idx_refresh_tokens_user ON refresh_tokens (user_id);
CREATE INDEX IF NOT EXISTS idx_refresh_tokens_family ON refresh_tokens (family_id);

CREATE TABLE IF NOT EXISTS organizations (
    id              UUID            NOT NULL,
    name            VARCHAR(150)    NOT NULL,
    legal_name      VARCHAR(200),
    slug            VARCHAR(120)    NOT NULL,
    status          VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE',
    contact_email   VARCHAR(255)    NOT NULL,
    contact_phone   VARCHAR(40),
    country_code    VARCHAR(2),
    timezone        VARCHAR(64)     NOT NULL DEFAULT 'UTC',
    version         BIGINT          NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ     NOT NULL,
    updated_at      TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_organizations PRIMARY KEY (id),
    CONSTRAINT uq_organizations_slug UNIQUE (slug),
    CONSTRAINT chk_organizations_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'DEACTIVATED'))
);

CREATE INDEX IF NOT EXISTS idx_organizations_status ON organizations (status);

CREATE TABLE IF NOT EXISTS organization_memberships (
    id              UUID            NOT NULL,
    organization_id UUID            NOT NULL,
    user_id         UUID            NOT NULL,
    role            VARCHAR(30)     NOT NULL,
    status          VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE',
    joined_at       TIMESTAMPTZ     NOT NULL,
    version         BIGINT          NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ     NOT NULL,
    updated_at      TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_organization_memberships PRIMARY KEY (id),
    CONSTRAINT fk_org_memberships_org FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_org_memberships_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uq_org_membership_org_user UNIQUE (organization_id, user_id),
    CONSTRAINT chk_org_membership_role CHECK (role IN ('OWNER', 'ADMIN', 'BILLING_ADMIN', 'DEVELOPER', 'VIEWER')),
    CONSTRAINT chk_org_membership_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'REMOVED'))
);

CREATE INDEX IF NOT EXISTS idx_org_memberships_user ON organization_memberships (user_id, status);
CREATE INDEX IF NOT EXISTS idx_org_memberships_org ON organization_memberships (organization_id, status);

CREATE TABLE IF NOT EXISTS audit_logs (
    id              UUID            NOT NULL,
    actor_user_id   UUID,
    actor_role      VARCHAR(40)     NOT NULL,
    organization_id UUID,
    action          VARCHAR(80)     NOT NULL,
    entity_type     VARCHAR(60)     NOT NULL,
    entity_id       UUID            NOT NULL,
    metadata        JSONB           NOT NULL DEFAULT '{}'::jsonb,
    ip_address      VARCHAR(45),
    correlation_id  VARCHAR(64),
    created_at      TIMESTAMPTZ     NOT NULL,
    CONSTRAINT pk_audit_logs PRIMARY KEY (id)
);

CREATE INDEX IF NOT EXISTS idx_audit_logs_org_ts ON audit_logs (organization_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_logs_entity ON audit_logs (entity_type, entity_id, created_at DESC);
