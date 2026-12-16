-- Immutable versions preserve the meaning of saved checklist bitmasks.
CREATE TABLE production_validation_template (
    version BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    items TEXT NOT NULL CHECK (length(items) > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO production_validation_template(items) VALUES
    (E'XML structure verified\nText and content verified\nFigures and tables verified\nReferences and footnotes verified\nValidation errors cleared');
CREATE TABLE production_validation_job_template (
    job_id UUID PRIMARY KEY REFERENCES jobs(id) ON DELETE CASCADE,
    template_version BIGINT NOT NULL REFERENCES production_validation_template(version)
);
INSERT INTO production_validation_job_template(job_id,template_version)
SELECT DISTINCT job_id, (SELECT min(version) FROM production_validation_template)
FROM production_validation_checklist;
-- 30 items, within the signed integer range of Java and JS bit operations.
ALTER TABLE production_validation_checklist DROP CONSTRAINT production_validation_checklist_checked_mask_check;
ALTER TABLE production_validation_checklist ADD CONSTRAINT production_validation_checklist_checked_mask_check CHECK (checked_mask BETWEEN 0 AND 1073741823);
