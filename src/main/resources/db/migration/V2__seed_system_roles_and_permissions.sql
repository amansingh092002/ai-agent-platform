-- Seed the system-level RBAC baseline: default roles available to every organization
-- (organization_id IS NULL) and the initial permission set for organization and agent
-- management. No organizations, members, or agent tables are created here.

INSERT INTO roles (id, organization_id, name, description, created_at, updated_at) VALUES
    (gen_random_uuid(), NULL, 'OWNER',  'Full control over the organization, including deletion', now(), now()),
    (gen_random_uuid(), NULL, 'ADMIN',  'Administrative access to the organization, its members, and its agents', now(), now()),
    (gen_random_uuid(), NULL, 'MEMBER', 'Standard access to work with agents within the organization', now(), now()),
    (gen_random_uuid(), NULL, 'VIEWER', 'Read-only access to the organization', now(), now());

INSERT INTO permissions (id, code, description, created_at, updated_at) VALUES
    (gen_random_uuid(), 'ORGANIZATION_VIEW',   'View organization details and settings', now(), now()),
    (gen_random_uuid(), 'ORGANIZATION_MANAGE', 'Update organization settings', now(), now()),
    (gen_random_uuid(), 'ORGANIZATION_DELETE', 'Delete the organization', now(), now()),
    (gen_random_uuid(), 'MEMBER_VIEW',         'View organization members', now(), now()),
    (gen_random_uuid(), 'MEMBER_MANAGE',       'Invite, remove, or change the role of organization members', now(), now()),
    (gen_random_uuid(), 'ROLE_MANAGE',         'Create and manage organization-specific roles', now(), now()),
    (gen_random_uuid(), 'AGENT_VIEW',          'View agents', now(), now()),
    (gen_random_uuid(), 'AGENT_MANAGE',        'Create, update, and delete agents', now(), now());

-- OWNER: every permission, including organization deletion.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r CROSS JOIN permissions p
WHERE r.name = 'OWNER' AND r.organization_id IS NULL;

-- ADMIN: every permission except organization deletion.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r CROSS JOIN permissions p
WHERE r.name = 'ADMIN' AND r.organization_id IS NULL
  AND p.code <> 'ORGANIZATION_DELETE';

-- MEMBER: can view the organization/members and fully work with agents.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.code IN ('ORGANIZATION_VIEW', 'MEMBER_VIEW', 'AGENT_VIEW', 'AGENT_MANAGE')
WHERE r.name = 'MEMBER' AND r.organization_id IS NULL;

-- VIEWER: read-only across the board.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.code IN ('ORGANIZATION_VIEW', 'MEMBER_VIEW', 'AGENT_VIEW')
WHERE r.name = 'VIEWER' AND r.organization_id IS NULL;
