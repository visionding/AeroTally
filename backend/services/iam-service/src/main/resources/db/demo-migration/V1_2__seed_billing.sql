-- Demo billing catalog additions and tenant subscription management permission.
-- Prices are demo values in cents; no real payment channel is integrated.

UPDATE subscription_plan SET price_cents = 29900 WHERE code = 'pro' AND price_cents = 0;

INSERT INTO subscription_plan (code, name, features, calc_quota, price_cents)
SELECT 'enterprise', '企业版',
       '{"fleet": true, "baselineData": true, "apiKeys": true, "webhooks": true, "auditLog": true, "prioritySupport": true}'::jsonb,
       10000, 99900
WHERE NOT EXISTS (SELECT 1 FROM subscription_plan WHERE code = 'enterprise');

INSERT INTO permission (code, name)
SELECT 'subscription:manage', '管理套餐订单'
WHERE NOT EXISTS (SELECT 1 FROM permission WHERE code = 'subscription:manage');

INSERT INTO role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM role r, permission p
WHERE r.code = 'TENANT_ADMIN'
  AND p.code = 'subscription:manage'
  AND NOT EXISTS (
      SELECT 1 FROM role_permission rp WHERE rp.role_id = r.id AND rp.permission_id = p.id
  );
