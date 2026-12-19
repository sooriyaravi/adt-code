-- Allow one retired allocation to have several distinct successor allocations.
ALTER TABLE production_task_handovers DROP CONSTRAINT production_task_handovers_from_assignment_id_key;
ALTER TABLE production_task_handovers ADD CONSTRAINT production_task_handovers_from_to_key UNIQUE (from_assignment_id,to_assignment_id);
CREATE TABLE production_task_rechecks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id UUID NOT NULL,
    record_id UUID NOT NULL,
    task_id UUID NOT NULL REFERENCES tasks(id),
    from_assignment_id UUID NOT NULL REFERENCES task_employee_assignments(id),
    to_assignment_id UUID NOT NULL UNIQUE REFERENCES task_employee_assignments(id),
    reason TEXT NOT NULL,
    created_by UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
