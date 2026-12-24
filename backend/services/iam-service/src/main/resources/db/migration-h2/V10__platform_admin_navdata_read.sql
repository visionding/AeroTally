-- Platform admins manage navdata via navdata:write and also read listings/details via navdata:read.

INSERT INTO role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM role r, permission p
WHERE r.code = 'PLATFORM_ADMIN'
  AND p.code = 'navdata:read'
  AND NOT EXISTS (
      SELECT 1 FROM role_permission rp
      WHERE rp.role_id = r.id AND rp.permission_id = p.id
  );
