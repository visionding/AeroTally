-- Demo-grade subscription orders. No real payment provider is integrated.

CREATE TABLE subscription_order (
    id               BIGSERIAL PRIMARY KEY,
    order_no         VARCHAR(48) NOT NULL UNIQUE,
    tenant_id        BIGINT      NOT NULL REFERENCES tenant (id),
    user_id          BIGINT      NOT NULL REFERENCES user_account (id),
    plan_id          BIGINT      NOT NULL REFERENCES subscription_plan (id),
    amount_cents     INTEGER     NOT NULL,
    currency         VARCHAR(8)  NOT NULL DEFAULT 'CNY',
    status           VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    payment_provider VARCHAR(16) NOT NULL DEFAULT 'DEMO',
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    paid_at          TIMESTAMPTZ
);

CREATE INDEX idx_subscription_order_tenant_created ON subscription_order (tenant_id, created_at DESC);
