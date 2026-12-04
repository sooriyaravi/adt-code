-- Distinguish deleted suffixes from deliberately inactive suffixes.
-- Keep historical codes and numbering available to existing work records.
ALTER TABLE production_split_suffixes
    ADD COLUMN deleted BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT production_split_suffixes_deleted_inactive CHECK (NOT deleted OR NOT active);
