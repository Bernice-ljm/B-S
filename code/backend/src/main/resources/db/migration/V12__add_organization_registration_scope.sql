-- Internal scope for organization-wide administrator registration.
-- It is excluded from the public department picker and must not be used as a business department.
INSERT INTO departments (department_code, name, parent_id, status)
SELECT 'ORGANIZATION_SCOPE', '全组织', NULL, 'ACTIVE'
WHERE NOT EXISTS (
    SELECT 1 FROM departments WHERE department_code = 'ORGANIZATION_SCOPE'
);
