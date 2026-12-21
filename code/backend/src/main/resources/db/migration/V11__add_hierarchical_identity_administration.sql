-- Hierarchical identity administration. ROOT_ADMIN is deliberately unavailable
-- through public registration and only approves organization-wide administrators.
INSERT INTO roles (role_key, display_name, status)
VALUES ('DEPARTMENT_ADMIN', '部门系统管理员', 'ACTIVE'),
       ('ROOT_ADMIN', '最高级管理员审批账号', 'ACTIVE');

-- A dedicated acceptance/bootstrap principal keeps the highest approval role
-- separate from the existing organization administrator. Its BCrypt hash is
-- copied from the existing local acceptance administrator without storing a
-- plaintext password in the migration.
INSERT INTO users (department_id, username, full_name, email, password_hash, status, authorization_version)
SELECT department_id, 'root.approver', '最高级管理员审批账号', 'root.approver@example.test',
       password_hash, 'ACTIVE', 0
FROM users
WHERE username = 'admin.demo'
  AND NOT EXISTS (SELECT 1 FROM users WHERE username = 'root.approver');

INSERT INTO user_roles (user_id, role_id, granted_by)
SELECT root_user.id, role.id, root_user.id
FROM users root_user
JOIN roles role ON role.role_key IN ('EMPLOYEE', 'ROOT_ADMIN')
WHERE root_user.username = 'root.approver'
  AND NOT EXISTS (
      SELECT 1 FROM user_roles existing
      WHERE existing.user_id = root_user.id AND existing.role_id = role.id
  );
