-- These tables are exclusively for simulation. No real payments are created here.
CREATE TABLE payroll_test_batches (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
 year SMALLINT NOT NULL CHECK(year BETWEEN 2000 AND 9999),
 month SMALLINT NOT NULL CHECK(month BETWEEN 0 AND 11),
 status VARCHAR(24) NOT NULL CHECK(status IN ('DRAFT','APPROVED','TEST_SUCCESS','TEST_FAILED','TEST_PARTIAL','CANCELLED')),
 scheduled_date DATE NOT NULL,
 created_by UUID NOT NULL,
 created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 approved_by UUID,
 approved_at TIMESTAMPTZ,
 executed_at TIMESTAMPTZ
);
CREATE INDEX idx_payroll_test_batches_month ON payroll_test_batches(year,month);
CREATE TABLE payroll_test_items (
 batch_id UUID NOT NULL REFERENCES payroll_test_batches(id),
 employee_id UUID NOT NULL,
 year SMALLINT NOT NULL CHECK(year BETWEEN 2000 AND 9999),
 month SMALLINT NOT NULL CHECK(month BETWEEN 0 AND 11),
 employee_name TEXT NOT NULL,
 amount NUMERIC(12,2) NOT NULL CHECK(amount > 0),
 bank_name VARCHAR(100) NOT NULL,
 account_last4 VARCHAR(4) NOT NULL,
 bank_version UUID NOT NULL,
 status VARCHAR(24) NOT NULL CHECK(status IN ('DRAFT','APPROVED','TEST_SUCCESS','TEST_FAILED','CANCELLED')),
 test_reference VARCHAR(80),
 PRIMARY KEY(batch_id,employee_id)
);
-- A failed or cancelled test can be prepared again. Successful tests cannot be duplicated.
CREATE UNIQUE INDEX uq_payroll_test_active ON payroll_test_items(employee_id,year,month) WHERE status IN ('DRAFT','APPROVED','TEST_SUCCESS');
INSERT INTO permissions(resource,action,code,description) VALUES
 ('payroll_test','create','payroll_test.create','Prepare salary simulation batches'),
 ('payroll_test','update','payroll_test.update','Approve, cancel and execute salary simulation batches')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions(role_id,permission_id) SELECT r.id,p.id FROM roles r,permissions p WHERE r.name='Admin' AND p.code IN ('payroll_test.create','payroll_test.update') ON CONFLICT DO NOTHING;
