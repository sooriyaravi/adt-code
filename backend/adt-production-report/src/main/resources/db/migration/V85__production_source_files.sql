-- Register source PDF metadata separately from the generated allocation name.
CREATE TABLE production_source_files (
    id UUID PRIMARY KEY,
    job_id UUID NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    filename VARCHAR(255) NOT NULL,
    page_count INTEGER CHECK (page_count > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    registration_order BIGSERIAL NOT NULL,
    UNIQUE (job_id, id)
);
CREATE UNIQUE INDEX production_source_files_name_uq ON production_source_files(job_id, LOWER(filename));
-- Records may be drafts, materialized groups, or legacy assignment IDs.
CREATE TABLE production_work_source_links (
    job_id UUID NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    record_id UUID NOT NULL,
    source_file_id UUID NOT NULL,
    imported_file BOOLEAN NOT NULL DEFAULT FALSE,
    row_order BIGSERIAL NOT NULL,
    PRIMARY KEY (job_id, record_id),
    FOREIGN KEY (job_id, source_file_id) REFERENCES production_source_files(job_id,id) ON DELETE CASCADE
);
