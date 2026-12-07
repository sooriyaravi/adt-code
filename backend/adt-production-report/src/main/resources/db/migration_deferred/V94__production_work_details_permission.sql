-- Add a separate action grant; Production page visibility remains independent.
INSERT INTO permissions (resource, action, code, description)
VALUES ('production_work_details', 'manage', 'production_work_details.manage',
        'Perform actions in Production Work Details (viewing requires Production access)')
ON CONFLICT (code) DO NOTHING;

-- Preserve the standard Admin role's ability to configure and manage Work Details.
-- Other roles/users receive this grant explicitly via the existing Page Access UI.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r, permissions p
WHERE r.name = 'Admin' AND p.code = 'production_work_details.manage'
ON CONFLICT DO NOTHING;
