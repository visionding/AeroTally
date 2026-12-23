-- Bind quota idempotency records to a specific operation/request digest and track refunds.
ALTER TABLE quota_consume_idempotency ADD COLUMN operation VARCHAR(64);
ALTER TABLE quota_consume_idempotency ADD COLUMN request_hash VARCHAR(64);
ALTER TABLE quota_consume_idempotency ADD COLUMN refunded BOOLEAN NOT NULL DEFAULT FALSE;
