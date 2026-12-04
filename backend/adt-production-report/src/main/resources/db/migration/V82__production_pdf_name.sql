-- Filename is metadata of the Work Details row, independent of task publication.
ALTER TABLE production_work_drafts ADD COLUMN pdf_name VARCHAR(255);
ALTER TABLE task_employee_assignments ADD COLUMN production_pdf_name VARCHAR(255);
