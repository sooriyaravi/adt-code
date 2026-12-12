-- Preserve the actual Bulk Create operation; do not infer membership for older rows.
ALTER TABLE production_work_groups ADD COLUMN bulk_task_batch_id UUID;
CREATE INDEX idx_production_work_groups_bulk_batch ON production_work_groups(bulk_task_batch_id) WHERE bulk_task_batch_id IS NOT NULL;
