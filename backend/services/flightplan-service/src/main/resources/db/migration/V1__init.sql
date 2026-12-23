-- at_flightplan schema: flight plans, immutable calculation snapshots, tenant fleet registrations.

CREATE TABLE flight_plan (
    id                BIGSERIAL PRIMARY KEY,
    public_id         VARCHAR(40)  NOT NULL UNIQUE,
    tenant_id         BIGINT       NOT NULL,
    plan_no           VARCHAR(32)  NOT NULL,
    origin_icao       VARCHAR(4)   NOT NULL,
    destination_icao  VARCHAR(4)   NOT NULL,
    aircraft_type     VARCHAR(16)  NOT NULL,
    registration      VARCHAR(16),
    etd_utc           TIMESTAMPTZ  NOT NULL,
    input_json        TEXT         NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    current_version   INTEGER      NOT NULL DEFAULT 0,
    created_by        BIGINT       NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted           BOOLEAN      NOT NULL DEFAULT FALSE,
    lock_version      INTEGER      NOT NULL DEFAULT 0,
    CONSTRAINT uq_flight_plan_tenant_no UNIQUE (tenant_id, plan_no)
);

CREATE INDEX idx_flight_plan_tenant_created ON flight_plan (tenant_id, created_at DESC);
CREATE INDEX idx_flight_plan_tenant_status ON flight_plan (tenant_id, status);

CREATE TABLE flight_plan_snapshot (
    id                  BIGSERIAL PRIMARY KEY,
    plan_id             BIGINT       NOT NULL REFERENCES flight_plan (id),
    tenant_id           BIGINT       NOT NULL,
    version             INTEGER      NOT NULL,
    trigger_action      VARCHAR(16)  NOT NULL,
    triggered_by        BIGINT       NOT NULL,
    navdata_cycle       VARCHAR(16)  NOT NULL,
    weather_snapshot_at TIMESTAMPTZ  NOT NULL,
    input_json          TEXT         NOT NULL,
    result_json         TEXT         NOT NULL,
    calculated_at       TIMESTAMPTZ  NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_flight_plan_snapshot_plan_version UNIQUE (plan_id, version)
);

CREATE INDEX idx_flight_plan_snapshot_plan_version ON flight_plan_snapshot (plan_id, version);

CREATE TABLE aircraft_registration (
    id               BIGSERIAL PRIMARY KEY,
    tenant_id        BIGINT       NOT NULL,
    registration     VARCHAR(16)  NOT NULL,
    aircraft_type_id VARCHAR(16)  NOT NULL,
    status           VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_aircraft_registration_tenant UNIQUE (tenant_id, registration)
);

CREATE INDEX idx_aircraft_registration_tenant_type ON aircraft_registration (tenant_id, aircraft_type_id, status);
