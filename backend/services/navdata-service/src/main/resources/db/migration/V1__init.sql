-- at_navdata schema: global aeronautical reference data (no tenant_id).

CREATE TABLE navdata_cycle (
    id             BIGSERIAL PRIMARY KEY,
    airac_code     VARCHAR(16) NOT NULL UNIQUE,
    effective_from TIMESTAMPTZ NOT NULL,
    effective_to   TIMESTAMPTZ NOT NULL,
    status         VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    published_at   TIMESTAMPTZ
);

CREATE TABLE airport (
    id           BIGSERIAL PRIMARY KEY,
    icao         VARCHAR(4)   NOT NULL UNIQUE,
    iata         VARCHAR(3),
    name         VARCHAR(128) NOT NULL,
    city         VARCHAR(64)  NOT NULL,
    country      VARCHAR(64)  NOT NULL,
    lat          NUMERIC(9, 6) NOT NULL,
    lon          NUMERIC(9, 6) NOT NULL,
    elevation_ft INTEGER      NOT NULL DEFAULT 0,
    tz           VARCHAR(64),
    status       VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE'
);

CREATE TABLE runway (
    id          BIGSERIAL PRIMARY KEY,
    airport_id  BIGINT       NOT NULL REFERENCES airport (id) ON DELETE CASCADE,
    designator  VARCHAR(8)   NOT NULL,
    length_m    INTEGER      NOT NULL,
    heading_deg NUMERIC(5, 1),
    surface     VARCHAR(32),
    ils         BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX idx_runway_airport ON runway (airport_id);

CREATE TABLE waypoint (
    id     BIGSERIAL PRIMARY KEY,
    ident  VARCHAR(5)  NOT NULL UNIQUE,
    lat    NUMERIC(9, 6) NOT NULL,
    lon    NUMERIC(9, 6) NOT NULL,
    type   VARCHAR(16) NOT NULL DEFAULT 'FIX',
    region VARCHAR(32)
);

CREATE TABLE airway (
    id         BIGSERIAL PRIMARY KEY,
    designator VARCHAR(8)  NOT NULL UNIQUE,
    type       VARCHAR(16) NOT NULL DEFAULT 'RNAV',
    lower_ft   INTEGER,
    upper_ft   INTEGER
);

CREATE TABLE airway_segment (
    id          BIGSERIAL PRIMARY KEY,
    airway_id   BIGINT       NOT NULL REFERENCES airway (id) ON DELETE CASCADE,
    seq         INTEGER      NOT NULL,
    from_ident  VARCHAR(5)   NOT NULL,
    to_ident    VARCHAR(5)   NOT NULL,
    distance_nm NUMERIC(9, 2) NOT NULL,
    route_type  VARCHAR(16)  NOT NULL DEFAULT 'RNAV',
    CONSTRAINT uq_airway_segment UNIQUE (airway_id, seq)
);

CREATE INDEX idx_airway_segment_lookup ON airway_segment (airway_id, from_ident, to_ident);

CREATE TABLE aircraft_type (
    id             VARCHAR(16) PRIMARY KEY,
    icao_code      VARCHAR(16)  NOT NULL UNIQUE,
    name           VARCHAR(128) NOT NULL,
    category       VARCHAR(32)  NOT NULL,
    tas_kt         NUMERIC(7, 1) NOT NULL,
    fuel_flow_kg_h NUMERIC(9, 1) NOT NULL,
    mtow_kg        BIGINT       NOT NULL,
    mlw_kg         BIGINT       NOT NULL,
    mzfw_kg        BIGINT       NOT NULL,
    dow_kg         BIGINT       NOT NULL,
    max_fuel_kg    BIGINT       NOT NULL,
    runway_len_m   INTEGER      NOT NULL
);

CREATE TABLE fuel_policy (
    id     VARCHAR(32) PRIMARY KEY,
    name   VARCHAR(128) NOT NULL,
    params JSONB        NOT NULL
);
