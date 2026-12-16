-- Keep existing catalogue entries and job reference values unchanged.
ALTER TABLE job_reference_types ADD COLUMN color VARCHAR(7);
ALTER TABLE job_reference_types ADD CONSTRAINT job_reference_types_color_check
    CHECK (color IS NULL OR color ~ '^#[0-9A-Fa-f]{6}$');
