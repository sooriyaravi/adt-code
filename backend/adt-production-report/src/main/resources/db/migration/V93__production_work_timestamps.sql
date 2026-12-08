-- Work Details metadata only. No historical backfill or changes to executable tasks.
-- A pending slot follows the existing explicit publish/discard workflow.
CREATE TABLE production_work_timestamps (
    job_id UUID NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    record_id UUID NOT NULL,
    pending BOOLEAN NOT NULL,
    assigned_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    PRIMARY KEY (job_id, record_id, pending)
);
