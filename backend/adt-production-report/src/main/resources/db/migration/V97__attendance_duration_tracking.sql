-- Existing records remain manual/legacy; only new automatic check-ins opt in.
ALTER TABLE attendance_records ADD COLUMN duration_based BOOLEAN NOT NULL DEFAULT FALSE;
