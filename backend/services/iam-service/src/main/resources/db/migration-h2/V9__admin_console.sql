-- Admin console support (H2 local demo): plan description and per-tenant quota override.

ALTER TABLE subscription_plan ADD COLUMN description VARCHAR(500);

ALTER TABLE tenant_subscription ADD COLUMN quota_override INTEGER;
