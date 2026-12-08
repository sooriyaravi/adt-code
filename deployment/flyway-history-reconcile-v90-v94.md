# V90–V94 Flyway history reconciliation (administrator review)

**Status:** prepared, not executed on `adt_production`. The administrator reports that V90–V94 SQL was applied manually with `adtadmin`, while `flyway_schema_history` still ends at V89. The application now resolves V90–V94 from the primary migration location. Keep the application and all migration runners stopped during reconciliation; do not deploy this build first.

## Review before a production write

1. Confirm the database identity, PostgreSQL server, current role, schema, and the latest history row using a read-only session. Confirm that there are no failed rows and no V90–V94 history rows. Save the full history and a verified, restorable backup. Do not use the application's normal connection as an administrator.
2. On an isolated restore, compare the actual V90–V94 schema and data effects to a clean V94 migration made from these exact SQL files. Review at least: `tasks.chapter_article_batch` length 255; `production_work_groups.task_scope` length 255; uppercase suffix display names while IDs, codes, numbering, and active flags remain intact; `production_source_files.page_count_detected`; the full V93 timestamp table definition and its existing rows; the V94 permission and Admin role grant. Preserve all existing application records. Resolve every discrepancy before recording history. The SQL script's checks are a second gate, not a substitute for this comparison.
3. Verify the five migration files have these Git blob hashes and Flyway 9.22.3 checksums. They were measured before and after the move and against a correctly migrated isolated V94 database:

   | Version | Git blob SHA-1 | Flyway checksum |
   | --- | --- | ---: |
   | V90 | `03dbbfc7f6c9e34d86f465e8bf28eea6ff558669` | `1993010932` |
   | V91 | `d68973de36429ac3f1d9e4626eb7ecdabc004278` | `-271216881` |
   | V92 | `15b379d5d6afeeaa368276c3f2053dc483a9b8be` | `-417338201` |
   | V93 | `069515645f260560a11848394b6bd528929fcf62` | `-1866515613` |
   | V94 | `64416067123883eb732d22e0deab801f5f0f41f5` | `303956947` |

4. Rehearse [the transaction](flyway-history-reconcile-v90-v94.sql) against an isolated clone with the manual schema changes and V89 history. Run Flyway `validate` with the same application version and confirm V94 is current with zero pending migrations. Compare record counts and representative Work Details, suffix, source-file, timestamp, and access-control rows before and after. Do not use `repair`: it does not record manual migrations as successfully applied.

## Administrator execution, only after review

In a maintenance window, prevent concurrent application starts and Flyway runs. Reconfirm the backup and read-only checks immediately before executing the reviewed SQL transaction as `adtadmin` on the intended production database. Use `psql -X -v ON_ERROR_STOP=1 -f deployment/flyway-history-reconcile-v90-v94.sql` with connection details supplied through the administrator's secure environment. The script locks history, verifies the V89 baseline and key V90–V94 markers, inserts five canonical checksum rows, verifies V94, then commits. Any failed check aborts the transaction. The rows record **manual reconciliation** at the current time with `execution_time=0`; keep the original manual-change evidence and approval in the change record.

Afterward, inspect all five history rows and run Flyway `validate` and `info` in read-only mode using the released migration files. Confirm no pending or failed migration, and review the Work Details permission and representative records. Only then consider starting the updated application. If the checks fail, stop; investigate the mismatch or restore from the verified backup under the administrator's recovery plan. Application rollback alone cannot reverse database changes.

No production database action, cloud migration, credential change, GitHub push, or Azure deployment is part of this repository preparation.
