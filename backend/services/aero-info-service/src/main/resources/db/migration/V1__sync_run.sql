-- at_aero schema: provider pull ledger for monitoring (weather/NOTAM).

CREATE TABLE sync_run (
    id          BIGSERIAL PRIMARY KEY,
    public_id   VARCHAR(40)  NOT NULL UNIQUE,
    provider    VARCHAR(64)  NOT NULL,
    dataset     VARCHAR(16)  NOT NULL,
    started_at  TIMESTAMPTZ  NOT NULL,
    finished_at TIMESTAMPTZ  NOT NULL,
    duration_ms INTEGER      NOT NULL DEFAULT 0,
    status      VARCHAR(16)  NOT NULL,
    fetched     INTEGER      NOT NULL DEFAULT 0,
    upserted    INTEGER      NOT NULL DEFAULT 0,
    failed      INTEGER      NOT NULL DEFAULT 0,
    error_code  VARCHAR(64),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_sync_run_started ON sync_run (started_at DESC, id DESC);
CREATE INDEX idx_sync_run_dataset_status_finished ON sync_run (dataset, status, finished_at DESC);
CREATE INDEX idx_sync_run_dataset_status_id ON sync_run (dataset, status, id);
