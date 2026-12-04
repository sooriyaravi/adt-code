-- Remember the last explicitly saved PDF name independently of the split list order.
CREATE TABLE production_work_pdf_defaults (
    job_id UUID PRIMARY KEY REFERENCES jobs(id) ON DELETE CASCADE,
    pdf_name VARCHAR(255)
);
-- Existing releases did not record PDF edit timestamps. Use latest named draft as a one-time fallback.
INSERT INTO production_work_pdf_defaults(job_id,pdf_name)
SELECT DISTINCT ON (job_id) job_id,pdf_name
FROM production_work_drafts
WHERE pdf_name IS NOT NULL AND BTRIM(pdf_name) <> ''
ORDER BY job_id,created_at DESC,id DESC;
