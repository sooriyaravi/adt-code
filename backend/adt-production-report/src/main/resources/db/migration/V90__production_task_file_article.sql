-- Allow the entire File/Article name in the task's Chapter/Article/Batch field.
ALTER TABLE tasks ALTER COLUMN chapter_article_batch TYPE VARCHAR(255);
-- Keep the last published task scope independent of the local planning File Split.
-- Existing groups remain NULL and continue to use the legacy split-based comparison.
ALTER TABLE production_work_groups ADD COLUMN task_scope VARCHAR(255);
