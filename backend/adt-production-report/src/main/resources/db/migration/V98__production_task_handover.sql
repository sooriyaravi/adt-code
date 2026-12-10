-- Retain original allocation IDs and timer sessions. Closed transferred allocations
-- have no remaining work; the audit preserves their original page allocation.
ALTER TABLE task_employee_assignments ADD COLUMN transferred BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE task_employee_assignments ADD COLUMN handover_range VARCHAR(100);
CREATE TABLE production_task_handovers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    task_id UUID NOT NULL REFERENCES tasks(id),
    job_id UUID NOT NULL,
    record_id UUID NOT NULL,
    from_assignment_id UUID NOT NULL REFERENCES task_employee_assignments(id),
    to_assignment_id UUID NOT NULL REFERENCES task_employee_assignments(id),
    from_user_id UUID NOT NULL,
    to_user_id UUID NOT NULL,
    original_assigned_pages INTEGER NOT NULL,
    completed_pages INTEGER NOT NULL,
    transferred_pages INTEGER NOT NULL CHECK (transferred_pages > 0),
    remaining_range VARCHAR(100) NOT NULL,
    reason TEXT NOT NULL,
    transferred_by UUID NOT NULL,
    transferred_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (from_assignment_id)
);
