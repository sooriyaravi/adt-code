-- Preserve printed labels alongside existing positive ordinal boundaries.
ALTER TABLE production_work_drafts ADD COLUMN start_page_label VARCHAR(48);
ALTER TABLE production_work_drafts ADD COLUMN end_page_label VARCHAR(48);
