-- Save edits to already-created tasks without changing their live allocations until explicitly sent.
CREATE TABLE production_work_pending_changes (
    job_id UUID NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    record_id UUID NOT NULL,
    payload JSONB NOT NULL,
    baseline JSONB NOT NULL,
    PRIMARY KEY(job_id, record_id)
);
