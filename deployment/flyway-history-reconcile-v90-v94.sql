-- Administrator review only. Run on adt_production only after the runbook's
-- backup, isolated-clone rehearsal, schema comparison, and maintenance gate.
-- This records already-applied manual DDL; it does not execute V90-V94 again.
-- Tested Flyway version: 9.22.3. The values below came from an isolated,
-- correctly migrated V94 database using the unchanged repository SQL files.
BEGIN;
SET LOCAL lock_timeout = '5s';
LOCK TABLE public.flyway_schema_history IN ACCESS EXCLUSIVE MODE;

DO $reconcile$
DECLARE
    latest_version text;
BEGIN
    SELECT version INTO latest_version
    FROM public.flyway_schema_history ORDER BY installed_rank DESC LIMIT 1;
    IF latest_version IS DISTINCT FROM '89' THEN
        RAISE EXCEPTION 'Expected latest Flyway history version 89; found %', latest_version;
    END IF;
    IF EXISTS (SELECT 1 FROM public.flyway_schema_history WHERE NOT success)
       OR EXISTS (SELECT 1 FROM public.flyway_schema_history WHERE version IN ('90','91','92','93','94')) THEN
        RAISE EXCEPTION 'History contains a failed or V90-V94 entry; stop and investigate';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                   WHERE table_schema='public' AND table_name='tasks'
                     AND column_name='chapter_article_batch' AND character_maximum_length=255)
       OR NOT EXISTS (SELECT 1 FROM information_schema.columns
                      WHERE table_schema='public' AND table_name='production_work_groups'
                        AND column_name='task_scope' AND character_maximum_length=255) THEN
        RAISE EXCEPTION 'V90 schema markers do not match';
    END IF;
    IF EXISTS (SELECT 1 FROM public.production_split_suffixes WHERE name <> UPPER(name)) THEN
        RAISE EXCEPTION 'V91 uppercase suffix data check failed';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                   WHERE table_schema='public' AND table_name='production_source_files'
                     AND column_name='page_count_detected' AND data_type='boolean') THEN
        RAISE EXCEPTION 'V92 schema marker is absent';
    END IF;
    IF to_regclass('public.production_work_timestamps') IS NULL
       OR (SELECT count(*) FROM information_schema.columns
           WHERE table_schema='public' AND table_name='production_work_timestamps'
             AND column_name IN ('job_id','record_id','pending','assigned_at','completed_at')) <> 5 THEN
        RAISE EXCEPTION 'V93 timestamp table is absent or incomplete';
    END IF;
    IF (SELECT count(*) FROM public.permissions
        WHERE code='production_work_details.manage' AND resource='production_work_details' AND action='manage') <> 1
       OR (SELECT count(*) FROM public.role_permissions rp
           JOIN public.roles r ON r.id=rp.role_id
           JOIN public.permissions p ON p.id=rp.permission_id
           WHERE r.name='Admin' AND p.code='production_work_details.manage') <> 1 THEN
        RAISE EXCEPTION 'V94 permission or Admin grant does not match';
    END IF;
END
$reconcile$;

WITH expected(version, description, script, checksum) AS (
    VALUES
      ('90','production task file article','V90__production_task_file_article.sql',1993010932),
      ('91','production suffix uppercase','V91__production_suffix_uppercase.sql',-271216881),
      ('92','production source page detection','V92__production_source_page_detection.sql',-417338201),
      ('93','production work timestamps','V93__production_work_timestamps.sql',-1866515613),
      ('94','production work details permission','V94__production_work_details_permission.sql',303956947)
), ranked AS (
    SELECT (SELECT max(installed_rank) FROM public.flyway_schema_history)
           + row_number() OVER (ORDER BY version::integer) AS installed_rank,
           version, description, script, checksum
    FROM expected
)
INSERT INTO public.flyway_schema_history
    (installed_rank, version, description, type, script, checksum, installed_by, execution_time, success)
SELECT installed_rank, version, description, 'SQL', script, checksum, current_user, 0, TRUE
FROM ranked ORDER BY installed_rank;

DO $verify$
BEGIN
    IF (SELECT count(*) FROM public.flyway_schema_history
        WHERE version IN ('90','91','92','93','94') AND success) <> 5
       OR (SELECT version FROM public.flyway_schema_history
           ORDER BY installed_rank DESC LIMIT 1) <> '94' THEN
        RAISE EXCEPTION 'Reconciled history did not end at V94';
    END IF;
END
$verify$;
COMMIT;
