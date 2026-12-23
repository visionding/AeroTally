-- Demo seed data. NOT airworthiness data. Demo credentials (passwords documented in README):
--   admin@aerotally.dev / Admin@1234   (platform admin)
--   admin@demo.aero    / Demo@1234     (TENANT_ADMIN in demo)
--   dispatcher@demo.aero / Demo@1234   (DISPATCHER in demo)
--   viewer@demo.aero   / Demo@1234     (VIEWER in demo)
--   multi@demo.aero    / Demo@1234     (DISPATCHER in demo + VIEWER in north)

INSERT INTO tenant (code, name, status) VALUES
    ('demo', '云途航空', 'ACTIVE'),
    ('north', '北域通航', 'ACTIVE');

INSERT INTO subscription_plan (code, name, features, calc_quota, price_cents) VALUES
    ('starter', '入门版', '{"fleet": true, "baselineData": true}'::jsonb, 100, 0),
    ('pro', '专业版', '{"fleet": true, "baselineData": true, "apiKeys": true}'::jsonb, 1000, 0);

INSERT INTO tenant_subscription (tenant_id, plan_id, status)
SELECT t.id, p.id, 'ACTIVE'
FROM tenant t, subscription_plan p
WHERE t.code IN ('demo', 'north') AND p.code = 'starter';

INSERT INTO role (code, name, scope) VALUES
    ('PLATFORM_ADMIN', '平台管理员', 'PLATFORM'),
    ('TENANT_ADMIN', '租户管理员', 'TENANT'),
    ('DISPATCHER', '签派员', 'TENANT'),
    ('VIEWER', '只读成员', 'TENANT');

INSERT INTO permission (code, name) VALUES
    ('flightplan:read', '查看飞行计划'),
    ('flightplan:create', '新建/预览计算'),
    ('flightplan:update', '编辑/重算'),
    ('flightplan:delete', '归档/删除'),
    ('flightplan:export', '导出 OFP'),
    ('fleet:read', '查看机队'),
    ('fleet:write', '管理机队'),
    ('team:read', '查看团队成员'),
    ('team:manage', '管理团队成员'),
    ('subscription:read', '查看订阅用量'),
    ('navdata:read', '浏览航空数据'),
    ('navdata:write', '管理航空数据'),
    ('tenant:manage', '管理租户与套餐'),
    ('audit:read', '查看审计日志'),
    ('monitor:read', '查看运行监控'),
    ('developer:manage', '管理 API Key/Webhook'),
    ('setting:manage', '管理系统配置');

-- PLATFORM_ADMIN
INSERT INTO role_permission (role_id, permission_id)
SELECT r.id, p.id FROM role r, permission p
WHERE r.code = 'PLATFORM_ADMIN'
  AND p.code IN ('navdata:write', 'tenant:manage', 'audit:read', 'monitor:read', 'setting:manage');

-- TENANT_ADMIN
INSERT INTO role_permission (role_id, permission_id)
SELECT r.id, p.id FROM role r, permission p
WHERE r.code = 'TENANT_ADMIN'
  AND p.code IN (
      'flightplan:read', 'flightplan:create', 'flightplan:update', 'flightplan:delete', 'flightplan:export',
      'fleet:read', 'fleet:write', 'team:read', 'team:manage', 'subscription:read', 'navdata:read',
      'developer:manage'
  );

-- DISPATCHER
INSERT INTO role_permission (role_id, permission_id)
SELECT r.id, p.id FROM role r, permission p
WHERE r.code = 'DISPATCHER'
  AND p.code IN (
      'flightplan:read', 'flightplan:create', 'flightplan:update', 'flightplan:delete', 'flightplan:export',
      'fleet:read', 'navdata:read'
  );

-- VIEWER
INSERT INTO role_permission (role_id, permission_id)
SELECT r.id, p.id FROM role r, permission p
WHERE r.code = 'VIEWER'
  AND p.code IN ('flightplan:read', 'fleet:read', 'navdata:read');

INSERT INTO user_account (email, password_hash, display_name, status, is_platform_admin) VALUES
    ('admin@aerotally.dev', '$2y$10$XQrrRO6.ZJeFhykn.czrIO92kstyaOEfFN8ho58A6lzn.zFziXCU6', '平台管理员', 'ACTIVE', TRUE),
    ('admin@demo.aero', '$2y$10$Ds9MT77hb1ZXOqE0M7OeO.7j7Ps.Mm73drD3r9HqIsMCj9v1z.o/q', '张运营', 'ACTIVE', FALSE),
    ('dispatcher@demo.aero', '$2y$10$Ds9MT77hb1ZXOqE0M7OeO.7j7Ps.Mm73drD3r9HqIsMCj9v1z.o/q', '李签派', 'ACTIVE', FALSE),
    ('viewer@demo.aero', '$2y$10$Ds9MT77hb1ZXOqE0M7OeO.7j7Ps.Mm73drD3r9HqIsMCj9v1z.o/q', '王观察', 'ACTIVE', FALSE),
    ('multi@demo.aero', '$2y$10$Ds9MT77hb1ZXOqE0M7OeO.7j7Ps.Mm73drD3r9HqIsMCj9v1z.o/q', '赵多租户', 'ACTIVE', FALSE);

INSERT INTO tenant_member (tenant_id, user_id, role_id)
SELECT t.id, u.id, r.id
FROM tenant t, user_account u, role r
WHERE t.code = 'demo' AND u.email = 'admin@demo.aero' AND r.code = 'TENANT_ADMIN';

INSERT INTO tenant_member (tenant_id, user_id, role_id)
SELECT t.id, u.id, r.id
FROM tenant t, user_account u, role r
WHERE t.code = 'demo' AND u.email = 'dispatcher@demo.aero' AND r.code = 'DISPATCHER';

INSERT INTO tenant_member (tenant_id, user_id, role_id)
SELECT t.id, u.id, r.id
FROM tenant t, user_account u, role r
WHERE t.code = 'demo' AND u.email = 'viewer@demo.aero' AND r.code = 'VIEWER';

INSERT INTO tenant_member (tenant_id, user_id, role_id)
SELECT t.id, u.id, r.id
FROM tenant t, user_account u, role r
WHERE t.code = 'demo' AND u.email = 'multi@demo.aero' AND r.code = 'DISPATCHER';

INSERT INTO tenant_member (tenant_id, user_id, role_id)
SELECT t.id, u.id, r.id
FROM tenant t, user_account u, role r
WHERE t.code = 'north' AND u.email = 'multi@demo.aero' AND r.code = 'VIEWER';
