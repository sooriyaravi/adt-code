-- Keep incomplete production splits without weakening executable task constraints.
CREATE TABLE production_work_drafts (
    id UUID PRIMARY KEY,
    job_id UUID NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    employee_id UUID REFERENCES users(id) ON DELETE SET NULL,
    process_id UUID REFERENCES processes(id) ON DELETE SET NULL,
    chapter VARCHAR(200),
    isbn VARCHAR(100),
    start_page INTEGER CHECK (start_page IS NULL OR start_page >= 1),
    end_page INTEGER CHECK (end_page IS NULL OR end_page >= 1),
    assigned_date DATE,
    due_date DATE,
    remarks TEXT,
    status VARCHAR(30) CHECK (status IS NULL OR status IN ('Pending','In Progress','Completed')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CHECK (start_page IS NULL OR end_page IS NULL OR end_page >= start_page),
    CHECK (assigned_date IS NULL OR due_date IS NULL OR due_date >= assigned_date)
);
CREATE INDEX idx_production_work_drafts_job ON production_work_drafts(job_id);
