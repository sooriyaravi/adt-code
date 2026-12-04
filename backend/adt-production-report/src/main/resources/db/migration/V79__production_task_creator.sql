ALTER TABLE production_work_drafts ADD COLUMN task_creator_id UUID REFERENCES users(id) ON DELETE SET NULL;
