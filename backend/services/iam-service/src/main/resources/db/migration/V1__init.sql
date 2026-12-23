-- at_iam schema: tenants, users, memberships, RBAC, refresh tokens, audit log.

CREATE TABLE tenant (
    id         BIGSERIAL PRIMARY KEY,
    code       VARCHAR(32)  NOT NULL UNIQUE,
    name       VARCHAR(128) NOT NULL,
    status     VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE subscription_plan (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(32)  NOT NULL UNIQUE,
    name        VARCHAR(128) NOT NULL,
    features    JSONB        NOT NULL DEFAULT '{}'::jsonb,
    calc_quota  INTEGER      NOT NULL,
    price_cents INTEGER      NOT NULL DEFAULT 0,
    status      VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE'
);

CREATE TABLE tenant_subscription (
    id              BIGSERIAL PRIMARY KEY,
    tenant_id       BIGINT      NOT NULL REFERENCES tenant (id),
    plan_id         BIGINT      NOT NULL REFERENCES subscription_plan (id),
    starts_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    ends_at         TIMESTAMPTZ,
    used_calc_count INTEGER     NOT NULL DEFAULT 0,
    status          VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    CONSTRAINT uq_tenant_subscription_tenant UNIQUE (tenant_id)
);

CREATE TABLE user_account (
    id                BIGSERIAL PRIMARY KEY,
    email             VARCHAR(254) NOT NULL UNIQUE,
    password_hash     VARCHAR(100) NOT NULL,
    display_name      VARCHAR(100) NOT NULL,
    status            VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    is_platform_admin BOOLEAN      NOT NULL DEFAULT FALSE,
    token_version     INTEGER      NOT NULL DEFAULT 1,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE role (
    id    BIGSERIAL PRIMARY KEY,
    code  VARCHAR(32) NOT NULL UNIQUE,
    name  VARCHAR(64) NOT NULL,
    scope VARCHAR(16) NOT NULL
);

CREATE TABLE permission (
    id   BIGSERIAL PRIMARY KEY,
    code VARCHAR(64)  NOT NULL UNIQUE,
    name VARCHAR(100) NOT NULL
);

CREATE TABLE role_permission (
    role_id       BIGINT NOT NULL REFERENCES role (id),
    permission_id BIGINT NOT NULL REFERENCES permission (id),
    PRIMARY KEY (role_id, permission_id)
);

CREATE TABLE tenant_member (
    id         BIGSERIAL PRIMARY KEY,
    tenant_id  BIGINT      NOT NULL REFERENCES tenant (id),
    user_id    BIGINT      NOT NULL REFERENCES user_account (id),
    role_id    BIGINT      NOT NULL REFERENCES role (id),
    status     VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_tenant_member UNIQUE (tenant_id, user_id)
);

CREATE TABLE refresh_token (
    id               BIGSERIAL PRIMARY KEY,
    user_id          BIGINT      NOT NULL REFERENCES user_account (id),
    tenant_id        BIGINT REFERENCES tenant (id),
    membership_id    BIGINT REFERENCES tenant_member (id),
    token_hash       VARCHAR(64) NOT NULL UNIQUE,
    family_id        VARCHAR(36) NOT NULL,
    expires_at       TIMESTAMPTZ NOT NULL,
    revoked_at       TIMESTAMPTZ,
    replaced_by_hash VARCHAR(64),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_refresh_token_family ON refresh_token (family_id);
CREATE INDEX idx_refresh_token_user ON refresh_token (user_id);

CREATE TABLE audit_log (
    id            BIGSERIAL PRIMARY KEY,
    tenant_id     BIGINT,
    actor_id      BIGINT,
    action        VARCHAR(64) NOT NULL,
    resource_type VARCHAR(64),
    resource_id   VARCHAR(64),
    detail        JSONB       NOT NULL DEFAULT '{}'::jsonb,
    trace_id      VARCHAR(64),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_audit_log_tenant_created ON audit_log (tenant_id, created_at DESC);
