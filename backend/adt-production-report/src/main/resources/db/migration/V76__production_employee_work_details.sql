ALTER TABLE task_employee_assignments
    ADD COLUMN completed_page_range TEXT,
    ADD COLUMN completed_date DATE,
    ADD COLUMN production_remarks TEXT;

-- Only backfill completion dates from recorded completion events.
UPDATE task_employee_assignments a
SET completed_date = x.completed_date
FROM (SELECT task_id, user_id, MAX(COALESCE(end_time::date, log_date)) AS completed_date
      FROM time_logs WHERE status = 'FINISH' AND mark_task_completed = TRUE
      GROUP BY task_id, user_id) x
WHERE a.task_id = x.task_id AND a.user_id = x.user_id AND a.status = 'Completed';
