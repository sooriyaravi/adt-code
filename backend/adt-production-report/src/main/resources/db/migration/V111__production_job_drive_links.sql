-- Optional Google Drive sharing link, one per job. No existing data is rewritten.
CREATE TABLE production_job_drive_links (
    job_id UUID PRIMARY KEY REFERENCES jobs(id) ON DELETE CASCADE,
    drive_url VARCHAR(4096) NOT NULL
);
