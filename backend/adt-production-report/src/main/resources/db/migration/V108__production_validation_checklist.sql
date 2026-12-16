-- One validation checklist per actual QC/Valid employee assignment and job.
CREATE TABLE production_validation_checklist (
    job_id UUID NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    assignment_id UUID NOT NULL REFERENCES task_employee_assignments(id) ON DELETE CASCADE,
    completion_log_id UUID REFERENCES time_logs(id) ON DELETE SET NULL,
    checked_mask INTEGER NOT NULL DEFAULT 0 CHECK (checked_mask BETWEEN 0 AND 31),
    approved_at TIMESTAMPTZ,
    approved_by UUID,
    reopened BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (job_id, assignment_id)
);
