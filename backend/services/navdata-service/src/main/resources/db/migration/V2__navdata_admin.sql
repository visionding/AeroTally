-- AIRAC cycle counts and staged import jobs for admin management.

ALTER TABLE navdata_cycle ADD COLUMN airport_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE navdata_cycle ADD COLUMN airway_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE navdata_cycle ADD COLUMN waypoint_count INTEGER NOT NULL DEFAULT 0;

UPDATE navdata_cycle
SET airport_count = (SELECT COUNT(*) FROM airport),
    airway_count = (SELECT COUNT(*) FROM airway),
    waypoint_count = (SELECT COUNT(*) FROM waypoint)
WHERE status = 'ACTIVE';

CREATE TABLE airac_import_job (
    id             BIGSERIAL PRIMARY KEY,
    airac_code     VARCHAR(16)  NOT NULL,
    effective_from TIMESTAMPTZ  NOT NULL,
    effective_to   TIMESTAMPTZ  NOT NULL,
    status         VARCHAR(16)  NOT NULL,
    processed      INTEGER      NOT NULL DEFAULT 0,
    failed         INTEGER      NOT NULL DEFAULT 0,
    errors         VARCHAR(8000) NOT NULL DEFAULT '[]',
    payload        TEXT,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_airac_import_job_airac ON airac_import_job (airac_code, created_at DESC);
