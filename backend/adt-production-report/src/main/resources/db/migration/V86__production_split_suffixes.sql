-- Shared suffix catalogue, scoped to Work Details. Existing allocations keep their labels.
CREATE TABLE production_split_suffixes (
    id UUID PRIMARY KEY,
    category VARCHAR(3) NOT NULL CHECK (category IN ('FM','BDM','BKM')),
    code VARCHAR(30) NOT NULL CHECK (code ~ '^[a-z]{1,30}$'),
    name VARCHAR(30) NOT NULL,
    numbering VARCHAR(6) NOT NULL CHECK (numbering IN ('repeat','always')),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    display_order BIGSERIAL NOT NULL,
    UNIQUE(category,code)
);
INSERT INTO production_split_suffixes(id,category,code,name,numbering) VALUES
('a8600000-0000-4000-8000-000000000001','FM','fm','FM','repeat'),
('a8600000-0000-4000-8000-000000000002','FM','copy','Copy','repeat'),
('a8600000-0000-4000-8000-000000000003','FM','toc','Toc','repeat'),
('a8600000-0000-4000-8000-000000000004','FM','ack','Ack','repeat'),
('a8600000-0000-4000-8000-000000000005','FM','forw','Forw','repeat'),
('a8600000-0000-4000-8000-000000000006','FM','dedi','Dedi','repeat'),
('a8600000-0000-4000-8000-000000000007','BDM','part','Part','always'),
('a8600000-0000-4000-8000-000000000008','BDM','chap','Chap','always'),
('a8600000-0000-4000-8000-000000000009','BKM','ref','Ref','repeat'),
('a8600000-0000-4000-8000-000000000010','BKM','app','App','repeat'),
('a8600000-0000-4000-8000-000000000011','BKM','index','Index','repeat'),
('a8600000-0000-4000-8000-000000000012','BKM','con','Con','repeat');
