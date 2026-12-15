-- Transactional receipts for safe bulk retries. No existing tasks or allocations are modified.
CREATE TABLE production_bulk_operations (
    job_id UUID NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    operation_id UUID NOT NULL,
    actor_id UUID NOT NULL,
    operation_type VARCHAR(10) NOT NULL CHECK (operation_type IN ('CREATE','EDIT')),
    request_digest CHAR(64) NOT NULL,
    committed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (job_id, operation_id)
);
