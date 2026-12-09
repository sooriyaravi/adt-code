-- Independent per-record notepad; no changes to task allocations or existing rows.
CREATE TABLE production_work_notes (
    job_id UUID NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    record_key VARCHAR(100) NOT NULL,
    content TEXT NOT NULL,
    revision BIGINT NOT NULL CHECK (revision > 0),
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (job_id, record_key)
);
