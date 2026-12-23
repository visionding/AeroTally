-- Tenant-scoped end-to-end idempotency ledger for flight plan create/recalculate operations.
CREATE TABLE flight_plan_idempotency (
    tenant_id       BIGINT       NOT NULL,
    operation       VARCHAR(32)  NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    plan_id         BIGINT       NOT NULL REFERENCES flight_plan (id),
    response_json   TEXT         NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, operation, idempotency_key)
);

CREATE INDEX idx_flight_plan_idempotency_plan ON flight_plan_idempotency (plan_id);
