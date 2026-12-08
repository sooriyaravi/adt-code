-- NULL means historical provenance is unknown. Do not assume old counts were auto-detected.
ALTER TABLE production_source_files ADD COLUMN page_count_detected BOOLEAN;
