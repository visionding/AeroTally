-- Calculation observability: snapshot duration for p95 and a compact failure ledger for monitoring.

ALTER TABLE flight_plan_snapshot ADD COLUMN duration_ms BIGINT;

CREATE TABLE calc_failure (
    id          BIGSERIAL PRIMARY KEY,
    tenant_id   BIGINT       NOT NULL,
    plan_id     BIGINT,
    plan_no     VARCHAR(32),
    error_code  VARCHAR(64)  NOT NULL,
    message     VARCHAR(500) NOT NULL,
    trace_id    VARCHAR(64),
    occurred_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_calc_failure_occurred ON calc_failure (occurred_at DESC);
