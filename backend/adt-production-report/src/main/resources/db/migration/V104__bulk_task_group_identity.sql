-- Add persistent bulk task identity without modifying existing task records.
ALTER TABLE public.tasks
    ADD COLUMN IF NOT EXISTS bulk_task_group_id UUID;

CREATE INDEX IF NOT EXISTS idx_tasks_bulk_task_group_id
    ON public.tasks (bulk_task_group_id)
    WHERE bulk_task_group_id IS NOT NULL;
