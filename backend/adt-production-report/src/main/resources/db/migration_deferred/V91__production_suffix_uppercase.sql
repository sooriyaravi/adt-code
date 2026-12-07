-- Change the display name only. Stable lowercase codes, IDs, numbering,
-- active/deleted flags and historical allocation/task names are preserved.
UPDATE production_split_suffixes
SET name = UPPER(name)
WHERE name <> UPPER(name);
