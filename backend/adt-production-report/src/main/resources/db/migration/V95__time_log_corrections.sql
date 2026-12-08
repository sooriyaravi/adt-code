-- Administrative corrections only; never rewrite historical logs during migration.
INSERT INTO permissions (resource, action, code, description)
VALUES ('timelogs', 'update', 'timelogs.update', 'Correct closed Time Log records')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r, permissions p
WHERE r.name = 'Admin' AND p.code = 'timelogs.update'
ON CONFLICT DO NOTHING;

CREATE TABLE time_log_corrections (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL,
    log_date DATE NOT NULL,
    corrected_by UUID NOT NULL,
    corrected_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    reason TEXT NOT NULL,
    before_values JSONB NOT NULL,
    after_values JSONB NOT NULL
);
CREATE INDEX idx_time_log_corrections_user_date ON time_log_corrections(user_id, log_date, corrected_at DESC);
