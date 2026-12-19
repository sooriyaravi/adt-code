-- Optional per-job visual ordering. Does not change allocations, page ranges or tasks.
CREATE TABLE production_work_display_order (
    job_id UUID NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    record_id UUID NOT NULL,
    display_position INTEGER NOT NULL CHECK (display_position >= 0),
    PRIMARY KEY (job_id, record_id)
);
