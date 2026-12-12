CREATE TABLE payroll_test_config (
 id INTEGER PRIMARY KEY CHECK(id=1),
 provider VARCHAR(30) NOT NULL CHECK(provider IN ('INDIAN_BANK','OTHER')),
 auto_test BOOLEAN NOT NULL DEFAULT FALSE,
 updated_by UUID,
 updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
INSERT INTO payroll_test_config(id,provider) VALUES(1,'INDIAN_BANK');
CREATE TABLE payroll_test_events (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
 batch_id UUID NOT NULL REFERENCES payroll_test_batches(id),
 event VARCHAR(30) NOT NULL,
 actor UUID NOT NULL,
 detail TEXT NOT NULL,
 created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_payroll_test_events_batch ON payroll_test_events(batch_id,created_at);
