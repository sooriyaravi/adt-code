-- Manual salary ledger. Never infer payment details from historical statuses.
CREATE TABLE salary_payments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_id UUID NOT NULL,
    year SMALLINT NOT NULL CHECK (year BETWEEN 2000 AND 9999),
    month SMALLINT NOT NULL CHECK (month BETWEEN 0 AND 11),
    employee_code TEXT,
    employee_name TEXT NOT NULL,
    employee_role TEXT,
    gpay_number TEXT,
    base_salary NUMERIC(12,2) NOT NULL,
    loss_of_pay NUMERIC(12,2) NOT NULL,
    net_salary NUMERIC(12,2) NOT NULL,
    incentive NUMERIC(12,2) NOT NULL,
    advance NUMERIC(12,2) NOT NULL,
    paid_amount NUMERIC(12,2) NOT NULL CHECK (paid_amount > 0),
    payment_method VARCHAR(20) NOT NULL CHECK (payment_method IN ('GPAY','BANK_TRANSFER','CASH')),
    credited_date DATE NOT NULL,
    transaction_id VARCHAR(150),
    recorded_by UUID NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_salary_payment_month UNIQUE (employee_id, year, month),
    CONSTRAINT ck_salary_payment_reference CHECK (payment_method = 'CASH' OR (transaction_id IS NOT NULL AND length(trim(transaction_id)) > 0))
);
CREATE INDEX idx_salary_payments_month ON salary_payments(year, month);
-- No cascading employee/user foreign keys: preserve payment history even after account removal.
INSERT INTO permissions(resource, action, code, description) VALUES
 ('salary_credit','view','salary_credit.view','View confidential monthly salary payment records'),
 ('salary_credit','update','salary_credit.update','Record manually completed salary payments')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions(role_id, permission_id)
SELECT r.id,p.id FROM roles r, permissions p WHERE r.name='Admin' AND p.code IN ('salary_credit.view','salary_credit.update')
ON CONFLICT DO NOTHING;
