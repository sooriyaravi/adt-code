# Flyway V90–V94 restoration report

Prepared on 8 December 2026. This report describes repository and disposable local database work only. The stated production condition (manual V90–V94 changes with V89 history) is based on the administrator's report; no production connection was made.

## Changes

- Moved the five original V90–V94 SQL files from `db/migration_deferred` into `db/migration` without editing their bytes. Git blob hashes and Flyway checksums are recorded in the [reconciliation runbook](flyway-history-reconcile-v90-v94.md).
- Restored one Flyway migration location for all profiles. Removed the production V89 target, ignored future state, and deferred-history migration strategy. The application uses normal `migrate`; no code path calls `repair`. Flyway clean is explicitly disabled.
- Removed the V89 table-existence checks around Work Details timestamps. V93 storage now runs as intended after migration. Historical records with no timestamp metadata retain their date and show blank assignment/completion times instead of borrowing task creation time. No backfill or record deletion was added.
- Kept the V94 database permission grant and current backend access checks. No frontend files, authentication implementation, access-control rules, credentials, or other backend features were changed.
- Added an isolated PostgreSQL migration regression test and a guarded, transactional history reconciliation script for administrator review. Updated backend and deployment instructions to require reconciliation before this build starts against production.

## Verification

| Check | Result |
| --- | --- |
| Original versus moved V90–V94 Git blob hashes | All five unchanged |
| Disposable UTF-8 PostgreSQL 17.11 V00–V89 then V90–V94 | Passed; five pending migrations applied, V94 current, Flyway validation passed |
| Preexisting V89 suffix, Work Details draft/group, and source file | Passed; identities and data retained; V91 display name uppercase; new V90/V92 columns null for historical rows; no V93 timestamp backfill |
| Fresh disposable V00–V94 database | Passed; validation passed and V90–V94 history checksums matched the upgraded database |
| V94 permission and Admin role grant | Passed on isolated database |
| Timestamp and Work Details access unit tests | 5 and 3 tests passed, respectively |
| Reconciliation on a disposable V94-schema/V89-history clone | Passed; inserted five history rows, Flyway validated 95 migrations and found zero pending |
| Re-running reconciliation on that clone | Rejected because history was already V94; row count remained five |
| Frontend diff | None |
| `git diff --check` | Passed; only Git line-ending notices |

The first disposable cluster inherited WIN1252 and stopped at V28 because that older migration contains UTF-8 text. The tests were rerun with UTF-8 disposable databases and passed. Maven in the restricted workspace intermittently failed to read a cached dependency JAR on the first attempt; the completed runs passed. Flyway 9.22.3 warned that its tested PostgreSQL support ends before the local PostgreSQL 17.11 used here. Frontend tests were not run because frontend dependencies are absent locally; no frontend file was modified. The broader backend suite was not run because some existing tests use the default database connection. The targeted tests used only disposable databases on loopback.

## Release gate

The repository is ready for administrator review, not for production startup. On the reported production state, normal Flyway would try V90 again until history is reconciled. The administrator must verify the actual schema and data against the five scripts, rehearse on a restored clone, approve and execute the [reviewed transaction](flyway-history-reconcile-v90-v94.sql), and run Flyway validation before deployment. No production database, cloud migration, credentials, GitHub remote, or Azure deployment was changed.
