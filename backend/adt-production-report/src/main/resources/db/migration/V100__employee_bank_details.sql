-- Payroll-only beneficiary data; do not reuse invoice bank accounts.
CREATE TABLE payroll_employee_banks (
 employee_id UUID PRIMARY KEY REFERENCES attendance_employees(id) ON DELETE CASCADE,
 holder_name VARCHAR(150) NOT NULL,
 bank_name VARCHAR(100) NOT NULL,
 account_cipher TEXT NOT NULL,
 account_last4 VARCHAR(4) NOT NULL,
 ifsc VARCHAR(11) NOT NULL CHECK (ifsc ~ '^[A-Z]{4}0[A-Z0-9]{6}$'),
 account_type VARCHAR(10) NOT NULL CHECK (account_type IN ('SAVINGS','CURRENT')),
 reviewed BOOLEAN NOT NULL DEFAULT FALSE,
 version UUID NOT NULL,
 updated_by UUID NOT NULL,
 updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
INSERT INTO permissions(resource,action,code,description) VALUES
 ('payroll_bank','update','payroll_bank.update','Manage confidential employee bank details')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions(role_id,permission_id) SELECT r.id,p.id FROM roles r,permissions p WHERE r.name='Admin' AND p.code='payroll_bank.update' ON CONFLICT DO NOTHING;
