-- Email invitation links for adding tenant members (token stored as SHA-256 hash only).

CREATE TABLE team_invitation (
    id           BIGSERIAL PRIMARY KEY,
    tenant_id    BIGINT       NOT NULL REFERENCES tenant (id),
    email        VARCHAR(254) NOT NULL,
    display_name VARCHAR(100) NOT NULL,
    role_id      BIGINT       NOT NULL REFERENCES role (id),
    token_hash   VARCHAR(64)  NOT NULL UNIQUE,
    status       VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    expires_at   TIMESTAMPTZ  NOT NULL,
    accepted_at  TIMESTAMPTZ,
    created_by   BIGINT       NOT NULL REFERENCES user_account (id),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_team_invitation_tenant_created ON team_invitation (tenant_id, created_at DESC);
CREATE INDEX idx_team_invitation_tenant_email ON team_invitation (tenant_id, email);
