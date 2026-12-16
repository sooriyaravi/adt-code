-- Add the system-managed leave type without modifying existing requests or balances.
INSERT INTO leave_types (code, name, description, requires_approval, carry_forward, is_active)
VALUES ('UL', 'Uninformed Leave', 'Absence without a leave request', FALSE, FALSE, TRUE)
ON CONFLICT (code) DO NOTHING;
DO $$ BEGIN
    IF EXISTS (SELECT 1 FROM leave_types WHERE code='UL' AND (name <> 'Uninformed Leave' OR NOT is_active)) THEN
        RAISE EXCEPTION 'Reserved leave type UL conflicts with an existing leave type. Resolve before migration.';
    END IF;
END $$;
ALTER TABLE leave_requests ADD COLUMN record_source VARCHAR(10);
ALTER TABLE leave_requests ADD CONSTRAINT chk_leave_record_source
    CHECK (record_source IS NULL OR record_source IN ('AUTO','MANUAL','MIXED'));
-- A single durable checkpoint also serializes scheduler and leave request writes.
CREATE TABLE uninformed_leave_control (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    start_date DATE NOT NULL,
    next_date DATE NOT NULL
);
INSERT INTO uninformed_leave_control VALUES (1, (now() AT TIME ZONE 'Asia/Kolkata')::date,
    (now() AT TIME ZONE 'Asia/Kolkata')::date);
-- Pending requests are rechecked after review; corrections suppress recreation.
CREATE TABLE uninformed_leave_day_state (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    absence_date DATE NOT NULL,
    state VARCHAR(12) NOT NULL CHECK (state IN ('DEFERRED','SUPPRESSED')),
    PRIMARY KEY (user_id, absence_date)
);
CREATE INDEX idx_ul_day_state ON uninformed_leave_day_state(state, absence_date);
