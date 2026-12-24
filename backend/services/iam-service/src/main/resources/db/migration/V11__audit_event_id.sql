-- Consumer idempotency for at-audit-event: each outbox eventId is stored once.

ALTER TABLE audit_log ADD COLUMN event_id VARCHAR(64);

CREATE UNIQUE INDEX uq_audit_log_event_id ON audit_log (event_id);
