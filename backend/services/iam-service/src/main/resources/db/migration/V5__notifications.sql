-- In-app notification center for SaaS users.

CREATE TABLE notification (
    id            BIGSERIAL PRIMARY KEY,
    tenant_id     BIGINT        NOT NULL REFERENCES tenant (id),
    user_id       BIGINT        NOT NULL REFERENCES user_account (id),
    type          VARCHAR(64)   NOT NULL,
    title         VARCHAR(200)  NOT NULL,
    body          VARCHAR(1000) NOT NULL,
    resource_type VARCHAR(32),
    resource_id   VARCHAR(64),
    read_at       TIMESTAMPTZ,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX idx_notification_user_created ON notification (tenant_id, user_id, created_at DESC);
CREATE INDEX idx_notification_user_unread ON notification (tenant_id, user_id) WHERE read_at IS NULL;
