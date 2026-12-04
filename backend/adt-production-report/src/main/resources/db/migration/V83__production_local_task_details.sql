-- Production-only metadata and removal markers. Never delete executable tasks or work logs.
-- Identity uses job/task/employee, so ordinary Task edits that recreate assignment IDs
-- cannot resurrect a removed Production row or affect a different book on a shared task.
CREATE TABLE production_work_local_task_details (
    job_id UUID NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    hidden BOOLEAN NOT NULL DEFAULT FALSE,
    pdf_name_set BOOLEAN NOT NULL DEFAULT FALSE,
    pdf_name VARCHAR(255),
    PRIMARY KEY (job_id, task_id, user_id)
);
