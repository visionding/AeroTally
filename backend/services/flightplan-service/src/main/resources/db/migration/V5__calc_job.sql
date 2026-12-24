-- Async batch calculation jobs processed by the at-calc-requested worker.

CREATE TABLE calc_job (
    id            BIGSERIAL PRIMARY KEY,
    public_id     VARCHAR(40)  NOT NULL UNIQUE,
    tenant_id     BIGINT       NOT NULL,
    status        VARCHAR(16)  NOT NULL DEFAULT 'QUEUED',
    plan_id       BIGINT,
    plan_public_id VARCHAR(40),
    error_code    VARCHAR(64),
    error_message VARCHAR(500),
    request_json  TEXT         NOT NULL,
    requested_by  BIGINT       NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    started_at    TIMESTAMPTZ,
    finished_at   TIMESTAMPTZ,
    duration_ms   BIGINT
);

CREATE INDEX idx_calc_job_tenant_created ON calc_job (tenant_id, created_at DESC);
CREATE INDEX idx_calc_job_status ON calc_job (status);
