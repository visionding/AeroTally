-- Developer integration: tenant API keys and webhook subscriptions.

CREATE TABLE api_key (
    id           BIGSERIAL PRIMARY KEY,
    tenant_id    BIGINT       NOT NULL REFERENCES tenant (id),
    name         VARCHAR(50)  NOT NULL,
    prefix       VARCHAR(24)  NOT NULL,
    key_hash     VARCHAR(64)  NOT NULL UNIQUE,
    scopes       VARCHAR(512) NOT NULL DEFAULT '[]',
    expires_at   TIMESTAMPTZ,
    last_used_at TIMESTAMPTZ,
    revoked_at   TIMESTAMPTZ,
    created_by   BIGINT       NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_api_key_tenant_created ON api_key (tenant_id, created_at DESC);

CREATE TABLE webhook (
    id          BIGSERIAL PRIMARY KEY,
    tenant_id   BIGINT       NOT NULL REFERENCES tenant (id),
    url         VARCHAR(500) NOT NULL,
    events      VARCHAR(512) NOT NULL DEFAULT '[]',
    secret_hash VARCHAR(64)  NOT NULL,
    status      VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    created_by  BIGINT       NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_webhook_tenant_created ON webhook (tenant_id, created_at DESC);
