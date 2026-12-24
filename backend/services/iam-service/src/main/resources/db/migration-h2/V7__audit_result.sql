-- Explicit audit result column for filtering/export and login success/failure display.

ALTER TABLE audit_log
    ADD COLUMN result VARCHAR(16) NOT NULL DEFAULT 'SUCCESS';
