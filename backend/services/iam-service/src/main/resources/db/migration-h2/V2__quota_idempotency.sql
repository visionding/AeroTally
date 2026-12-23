-- Idempotency ledger for synchronous calculation quota consumption.
CREATE TABLE quota_consume_idempotency (
    tenant_id       BIGINT       NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    units           INTEGER      NOT NULL,
    used_after      INTEGER      NOT NULL,
    quota_after     INTEGER      NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, idempotency_key)
);
