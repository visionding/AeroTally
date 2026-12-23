-- Demo tenant fleet registrations. Tenant IDs match the demo tenant seed in iam-service (demo=1, north=2).
-- NOT operational fleet data.
INSERT INTO aircraft_registration (tenant_id, registration, aircraft_type_id, status) VALUES
    (1, 'B-1001', 'A320', 'ACTIVE'),
    (1, 'B-1002', 'A320', 'ACTIVE'),
    (1, 'B-2001', 'B738', 'ACTIVE'),
    (1, 'B-3001', 'A359', 'ACTIVE'),
    (2, 'B-9001', 'C919', 'ACTIVE');
