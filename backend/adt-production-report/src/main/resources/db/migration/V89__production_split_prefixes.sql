CREATE TABLE production_split_prefixes (
 code VARCHAR(12) PRIMARY KEY CHECK (code ~ '^[A-Z]{1,12}$'),
 color VARCHAR(7) NOT NULL CHECK (color ~ '^#[0-9A-Fa-f]{6}$'),
 active BOOLEAN NOT NULL DEFAULT TRUE,
 deleted BOOLEAN NOT NULL DEFAULT FALSE CHECK (NOT deleted OR NOT active),
 display_order BIGSERIAL NOT NULL
);
INSERT INTO production_split_prefixes(code,color) VALUES ('FM','#0369a1'),('BDM','#15803d'),('BKM','#7e22ce');
ALTER TABLE production_split_suffixes DROP CONSTRAINT production_split_suffixes_category_check;
ALTER TABLE production_split_suffixes ALTER COLUMN category TYPE VARCHAR(12);
ALTER TABLE production_split_suffixes ADD CONSTRAINT production_suffix_prefix_fk FOREIGN KEY(category) REFERENCES production_split_prefixes(code);
