-- Explicit split identity: never group unrelated legacy rows by their display label.
CREATE TABLE production_work_groups (
    id UUID PRIMARY KEY REFERENCES production_work_drafts(id) ON DELETE CASCADE,
    employee_ids UUID[] NOT NULL DEFAULT '{}',
    process_ids UUID[] NOT NULL DEFAULT '{}',
    materialized BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE TABLE production_work_group_members (
    group_id UUID NOT NULL REFERENCES production_work_groups(id) ON DELETE CASCADE,
    assignment_id UUID PRIMARY KEY REFERENCES task_employee_assignments(id) ON DELETE CASCADE
);
CREATE INDEX idx_production_work_group_members_group ON production_work_group_members(group_id);
