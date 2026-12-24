-- Platform-level system settings singleton row.

CREATE TABLE system_setting (
    id                           SMALLINT     PRIMARY KEY,
    default_alternate_radius_nm  INTEGER      NOT NULL,
    announcement                 VARCHAR(500) NOT NULL DEFAULT '',
    demo_banner_enabled          BOOLEAN      NOT NULL DEFAULT TRUE,
    updated_by                   BIGINT,
    updated_at                   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_system_setting_singleton CHECK (id = 1),
    CONSTRAINT ck_system_setting_alt_radius CHECK (default_alternate_radius_nm BETWEEN 50 AND 500)
);

INSERT INTO system_setting (id, default_alternate_radius_nm, announcement, demo_banner_enabled)
VALUES (1, 200, '', TRUE);
