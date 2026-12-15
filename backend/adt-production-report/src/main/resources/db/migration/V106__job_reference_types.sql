-- Shared Ref Type choices for Books & Jobs and Production.
-- Do not change or constrain existing jobs.reference_type values.
CREATE TABLE job_reference_types (
    code VARCHAR(50) PRIMARY KEY CHECK (code <> '' AND code <> '-'),
    display_order BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE,
    active BOOLEAN NOT NULL DEFAULT TRUE
);

INSERT INTO job_reference_types (code) VALUES
    ('BK-REF'), ('CH-REF'), ('BK/CH-REF'), ('FN-REF'),
    ('BK/FN-REF'), ('CH/FN-REF'), ('PG/FN-REF');

-- Retain custom types that may have been imported or saved previously.
INSERT INTO job_reference_types (code)
SELECT DISTINCT upper(btrim(reference_type))
FROM jobs
WHERE reference_type IS NOT NULL
  AND btrim(reference_type) NOT IN ('', '-')
  AND length(upper(btrim(reference_type))) <= 50
  AND reference_type !~ '[[:cntrl:]]'
ORDER BY 1
ON CONFLICT (code) DO NOTHING;
